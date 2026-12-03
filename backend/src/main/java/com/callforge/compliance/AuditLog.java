package com.callforge.compliance;

import com.callforge.identity.UserAccounts;
import com.callforge.identity.UserSummary;
import com.callforge.shared.AuditEvent;
import com.callforge.shared.Ids;
import com.callforge.shared.Page;
import com.callforge.workspace.Permission;
import com.callforge.workspace.WorkspaceAccess;
import jakarta.servlet.http.HttpServletRequest;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Stores audit events and answers queries over them. */
@Service
public class AuditLog {

    private final JdbcClient jdbc;
    private final JsonMapper json;
    private final UserAccounts users;

    AuditLog(JdbcClient jdbc, JsonMapper json, UserAccounts users) {
        this.jdbc = jdbc;
        this.json = json;
        this.users = users;
    }

    public record AuditEntry(UUID id, @Nullable UUID actorId, @Nullable String actorName, String action,
                             @Nullable String entityType, @Nullable UUID entityId, @Nullable String detail,
                             @Nullable String ip, @Nullable String userAgent, Instant createdAt) {
    }

    /**
     * Written in the publisher's transaction (just before it commits), so the record and the change
     * it describes are stored together. Without a transaction, e.g. a failed login, it is written at once.
     */
    @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT, fallbackExecution = true)
    @Transactional
    void on(AuditEvent event) {
        String ip = null;
        String userAgent = null;
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs) {
            HttpServletRequest request = attrs.getRequest();
            ip = request.getRemoteAddr();
            userAgent = truncate(request.getHeader("User-Agent"), 400);
        }
        jdbc.sql("""
                        insert into audit_events (id, workspace_id, actor_id, action, entity_type, entity_id, detail, ip, user_agent, created_at)
                        values (?, ?, ?, ?, ?, ?, cast(? as jsonb), ?, ?, ?)""")
                .param(Ids.newId()).param(event.workspaceId()).param(event.actorId()).param(event.action())
                .param(event.entityType()).param(event.entityId())
                .param(event.detail().isEmpty() ? null : json.writeValueAsString(event.detail()))
                .param(ip).param(userAgent).param(OffsetDateTime.now(ZoneOffset.UTC))
                .update();
    }

    @Transactional(readOnly = true)
    public Page<AuditEntry> forWorkspace(WorkspaceAccess access, @Nullable String actionPrefix, int page, int size) {
        access.require(Permission.MANAGE_WORKSPACE);
        String prefix = actionPrefix == null || actionPrefix.isBlank() ? "" : actionPrefix.trim();
        long total = jdbc.sql("select count(*) from audit_events where workspace_id = ? and action like ?")
                .param(access.workspaceId()).param(prefix + "%").query(Long.class).single();
        List<AuditEntry> items = withNames(jdbc.sql("""
                        select * from audit_events where workspace_id = ? and action like ?
                        order by created_at desc, id desc limit ? offset ?""")
                .param(access.workspaceId()).param(prefix + "%").param(size).param((long) page * size)
                .query(AuditLog::row).list());
        return new Page<>(items, total, page, size);
    }

    /** Account-level events (sign-ins, second factor, password) of one user. */
    @Transactional(readOnly = true)
    public List<AuditEntry> forAccount(UUID userId, int limit) {
        return withNames(jdbc.sql("""
                        select * from audit_events where actor_id = ? and workspace_id is null
                        order by created_at desc, id desc limit ?""")
                .param(userId).param(limit).query(AuditLog::row).list());
    }

    private List<AuditEntry> withNames(List<AuditEntry> rows) {
        Map<UUID, UserSummary> names = users.findAll(rows.stream().map(AuditEntry::actorId)
                .filter(java.util.Objects::nonNull).distinct().toList());
        return rows.stream().map(r -> {
            UserSummary u = r.actorId() == null ? null : names.get(r.actorId());
            return u == null ? r : new AuditEntry(r.id(), r.actorId(), u.fullName(), r.action(), r.entityType(), r.entityId(),
                    r.detail(), r.ip(), r.userAgent(), r.createdAt());
        }).toList();
    }

    private static AuditEntry row(java.sql.ResultSet rs, int n) throws java.sql.SQLException {
        return new AuditEntry(rs.getObject("id", UUID.class), rs.getObject("actor_id", UUID.class), null,
                rs.getString("action"), rs.getString("entity_type"), rs.getObject("entity_id", UUID.class),
                rs.getString("detail"), rs.getString("ip"), rs.getString("user_agent"),
                rs.getObject("created_at", OffsetDateTime.class).toInstant());
    }

    private static @Nullable String truncate(@Nullable String s, int max) {
        return s == null || s.length() <= max ? s : s.substring(0, max);
    }
}
