package com.callforge.workspace;

import com.callforge.identity.UserAccounts;
import com.callforge.identity.UserSummary;
import com.callforge.shared.AuditEvent;
import com.callforge.shared.BadRequestException;
import com.callforge.shared.ConflictException;
import com.callforge.shared.ForbiddenException;
import com.callforge.shared.NotFoundException;
import org.jspecify.annotations.Nullable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.DateTimeException;
import java.time.ZoneId;
import java.util.Currency;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Public API of the workspace module. */
@Service
@Transactional(readOnly = true)
public class Workspaces {

    private final WorkspaceRepository workspaces;
    private final WorkspaceMemberRepository members;
    private final UserAccounts users;
    private final ApplicationEventPublisher events;

    private final org.springframework.beans.factory.ObjectProvider<com.callforge.shared.PlanLimits> limits;

    Workspaces(WorkspaceRepository workspaces, WorkspaceMemberRepository members, UserAccounts users,
               ApplicationEventPublisher events, org.springframework.beans.factory.ObjectProvider<com.callforge.shared.PlanLimits> limits) {
        this.limits = limits;
        this.workspaces = workspaces;
        this.members = members;
        this.users = users;
        this.events = events;
    }

    public record Signup(UserSummary user, WorkspaceSummary workspace) {
    }

    /** Registers a user together with their first workspace, atomically. */
    @Transactional
    public Signup signup(String email, String password, String fullName, String workspaceName, String locale) {
        UserSummary user = users.register(email, password, fullName, locale == null ? "hu" : locale);
        boolean english = "en".equals(user.locale());
        WorkspaceSummary ws = create(workspaceName, user.id(), english ? "US" : "HU", english ? "USD" : "HUF",
                english ? "UTC" : "Europe/Budapest", user.locale());
        return new Signup(user, ws);
    }

    @Transactional
    public WorkspaceSummary create(String name, UUID ownerId, String region, String currency, String timezone, String locale) {
        validateSettings(region, currency, timezone);
        Workspace workspace = workspaces.save(new Workspace(name, region, currency, timezone));
        members.save(new WorkspaceMember(workspace.getId(), ownerId, WorkspaceRole.OWNER));
        events.publishEvent(new WorkspaceCreated(workspace.getId(), ownerId, locale));
        return toSummary(workspace, WorkspaceRole.OWNER);
    }

    public List<WorkspaceSummary> forUser(UUID userId) {
        return members.findByUser(userId).stream()
                .map(m -> toSummary(workspaces.findById(m.getId().workspaceId()).orElseThrow(), m.getRole()))
                .toList();
    }

    /** Resolves and verifies the caller's access to a workspace; empty if not a member. */
    public Optional<WorkspaceAccess> access(UUID workspaceId, UUID userId) {
        return members.findById(new WorkspaceMember.Id(workspaceId, userId))
                .flatMap(m -> workspaces.findById(workspaceId).map(w -> new WorkspaceAccess(
                        workspaceId, userId, m.getRole(), w.getDefaultRegion(), w.getCurrency(), w.getTimezone())));
    }

    /** Suspended workspaces are closed to their members until a platform operator reactivates them. */
    public boolean isSuspended(UUID workspaceId) {
        return workspaces.findById(workspaceId).map(w -> w.getSuspendedAt() != null).orElse(false);
    }

    /** Platform administration: suspends or reactivates a workspace (reason null = reactivate). */
    @Transactional
    public void setSuspended(UUID workspaceId, @Nullable String reason, UUID operatorId) {
        Workspace w = workspaces.findById(workspaceId).orElseThrow(() -> new NotFoundException("Workspace", workspaceId));
        if (reason == null) {
            if (w.getSuspendedAt() == null) return;
            w.reactivate();
            events.publishEvent(AuditEvent.workspace(workspaceId, operatorId, "platform.workspace_reactivated", "workspace", workspaceId, Map.of()));
        } else {
            w.suspend(reason);
            events.publishEvent(AuditEvent.workspace(workspaceId, operatorId, "platform.workspace_suspended", "workspace", workspaceId,
                    Map.of("reason", reason)));
        }
    }

    public boolean isMember(UUID workspaceId, UUID userId) {
        return members.existsById(new WorkspaceMember.Id(workspaceId, userId));
    }

    public List<MemberSummary> members(UUID workspaceId) {
        List<WorkspaceMember> list = members.findByWorkspace(workspaceId);
        Map<UUID, UserSummary> byId = users.findAll(list.stream().map(m -> m.getId().userId()).toList());
        return list.stream().map(m -> {
            UserSummary u = byId.get(m.getId().userId());
            return new MemberSummary(u.id(), u.email(), u.fullName(), m.getRole(), m.getDailyCallGoal(), m.getJoinedAt());
        }).toList();
    }

    @Transactional
    public WorkspaceSummary update(WorkspaceAccess access, String name, String region, String currency, String timezone) {
        access.require(Permission.MANAGE_WORKSPACE);
        validateSettings(region, currency, timezone);
        Workspace w = workspaces.findById(access.workspaceId()).orElseThrow();
        w.update(name, region, currency, timezone);
        audit(access, "workspace.updated", "workspace", access.workspaceId(),
                Map.of("name", name, "region", region, "currency", currency, "timezone", timezone));
        return toSummary(w, access.role());
    }

    /** Adds an existing user account to the workspace. E-mail invitations come with the notification module. */
    @Transactional
    public MemberSummary addMember(WorkspaceAccess access, String email, WorkspaceRole role) {
        access.require(Permission.MANAGE_MEMBERS);
        guardOwnerAssignment(access, role);
        UserSummary user = users.findByEmail(email)
                .orElseThrow(() -> new NotFoundException("User", email));
        if (isMember(access.workspaceId(), user.id())) {
            throw new ConflictException("User is already a member of this workspace");
        }
        limits.ifAvailable(l -> l.requireSeat(access.workspaceId()));
        WorkspaceMember m = members.save(new WorkspaceMember(access.workspaceId(), user.id(), role));
        audit(access, "member.added", "user", user.id(), Map.of("email", user.email(), "role", role.name()));
        events.publishEvent(new MemberAdded(access.workspaceId(), workspaces.findById(access.workspaceId()).orElseThrow().getName(),
                user.id(), role, access.userId()));
        return new MemberSummary(user.id(), user.email(), user.fullName(), role, null, m.getJoinedAt());
    }

    @Transactional
    public void updateMember(WorkspaceAccess access, UUID userId, WorkspaceRole role, Integer dailyCallGoal) {
        access.require(Permission.MANAGE_MEMBERS);
        WorkspaceMember m = members.findById(new WorkspaceMember.Id(access.workspaceId(), userId))
                .orElseThrow(() -> new NotFoundException("Member", userId));
        if (role != null && role != m.getRole()) {
            guardOwnerAssignment(access, role);
            if (m.getRole() == WorkspaceRole.OWNER) {
                guardOwnerAssignment(access, WorkspaceRole.OWNER);
                ensureAnotherOwner(access.workspaceId());
            }
            audit(access, "member.role_changed", "user", userId, Map.of("from", m.getRole().name(), "to", role.name()));
            m.changeRole(role);
        }
        m.setDailyCallGoal(dailyCallGoal);
    }

    @Transactional
    public void removeMember(WorkspaceAccess access, UUID userId) {
        access.require(Permission.MANAGE_MEMBERS);
        WorkspaceMember m = members.findById(new WorkspaceMember.Id(access.workspaceId(), userId))
                .orElseThrow(() -> new NotFoundException("Member", userId));
        if (m.getRole() == WorkspaceRole.OWNER) {
            guardOwnerAssignment(access, WorkspaceRole.OWNER);
            ensureAnotherOwner(access.workspaceId());
        }
        members.delete(m);
        audit(access, "member.removed", "user", userId, Map.of("role", m.getRole().name()));
    }

    private void audit(WorkspaceAccess access, String action, String entityType, UUID entityId, Map<String, ?> detail) {
        events.publishEvent(AuditEvent.workspace(access.workspaceId(), access.userId(), action, entityType, entityId, detail));
    }

    private void guardOwnerAssignment(WorkspaceAccess access, WorkspaceRole role) {
        if (role == WorkspaceRole.OWNER && access.role() != WorkspaceRole.OWNER) {
            throw new ForbiddenException("Only owners can grant or revoke the owner role");
        }
    }

    private void ensureAnotherOwner(UUID workspaceId) {
        if (members.countOwners(workspaceId) <= 1) {
            throw new ConflictException("A workspace must keep at least one owner");
        }
    }

    private static void validateSettings(String region, String currency, String timezone) {
        if (region == null || !List.of(Locale.getISOCountries()).contains(region.toUpperCase())) {
            throw new BadRequestException("Unknown region: " + region);
        }
        try {
            Currency.getInstance(currency.toUpperCase());
            ZoneId.of(timezone);
        } catch (IllegalArgumentException | DateTimeException | NullPointerException e) {
            throw new BadRequestException("Invalid currency or timezone");
        }
    }

    private static WorkspaceSummary toSummary(Workspace w, WorkspaceRole role) {
        return new WorkspaceSummary(w.getId(), w.getName(), w.getDefaultRegion(), w.getCurrency(), w.getTimezone(), role, w.getSuspendedAt());
    }
}
