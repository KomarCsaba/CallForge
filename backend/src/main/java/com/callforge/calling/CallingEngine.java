package com.callforge.calling;

import org.jspecify.annotations.Nullable;

import com.callforge.campaign.CampaignView;
import com.callforge.campaign.Campaigns;
import com.callforge.lead.LeadCommands.CallResult;
import com.callforge.lead.LeadCommands.LeadFilter;
import com.callforge.lead.LeadViews.LeadDetails;
import com.callforge.lead.LeadViews.PhoneView;
import com.callforge.lead.Leads;
import com.callforge.lead.PhoneNumbers;
import com.callforge.shared.BadRequestException;
import com.callforge.shared.ConflictException;
import com.callforge.shared.ForbiddenException;
import com.callforge.shared.NotFoundException;
import com.callforge.workspace.Permission;
import com.callforge.workspace.WorkspaceAccess;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Public API of the calling module: the call session workflow. */
@Service
@Transactional(readOnly = true)
public class CallingEngine {

    public record SessionView(UUID id, UUID campaignId, Instant startedAt, @Nullable Instant endedAt, long completedCalls) {
    }

    public record CallView(UUID id, UUID leadId, @Nullable UUID campaignId, UUID userId, @Nullable String phone, CallMode mode,
                           Instant startedAt, @Nullable Instant endedAt, @Nullable Integer durationSeconds, @Nullable UUID outcomeId,
                           @Nullable String outcomeCode, @Nullable String notes) {
    }

    /** What the calling screen shows: the claimed lead, its history and queue progress. */
    public record NextLead(UUID queueItemId, int attempts, int maxAttempts, LeadDetails lead, @Nullable PhoneView dialPhone,
                           List<CallView> history, QueueStats queue) {
    }

    public record NextLeadResponse(@Nullable NextLead item, QueueStats queue) {
    }

    public record StartCall(UUID leadId, @Nullable UUID sessionId, @Nullable UUID queueItemId, @Nullable String phone, @Nullable CallMode mode) {
    }

    /** A call as the telephony module sees it when the provider asks what to dial. */
    public record ProviderCall(UUID id, UUID workspaceId, UUID userId, @Nullable String phone, CallMode mode,
                               Instant startedAt, boolean completed, @Nullable String providerCallSid) {
    }

    public record CompleteCall(UUID outcomeId, @Nullable String notes, @Nullable Integer durationSeconds, @Nullable Instant callbackAt) {
    }

    private final CallQueue queue;
    private final QueueItemRepository queueItems;
    private final CallSessionRepository sessions;
    private final CallRepository calls;
    private final CallOutcomeRepository outcomes;
    private final Campaigns campaigns;
    private final Leads leads;
    private final ApplicationEventPublisher events;
    private final Duration lockDuration;
    private final org.springframework.jdbc.core.simple.JdbcClient jdbc;
    private final com.callforge.platform.FeatureFlags features;

    CallingEngine(CallQueue queue, QueueItemRepository queueItems, CallSessionRepository sessions,
                  CallRepository calls, CallOutcomeRepository outcomes, Campaigns campaigns, Leads leads,
                  ApplicationEventPublisher events,
                  @Value("${callforge.calling.lock-duration:20m}") Duration lockDuration,
                  org.springframework.jdbc.core.simple.JdbcClient jdbc, com.callforge.platform.FeatureFlags features) {
        this.jdbc = jdbc;
        this.features = features;
        this.queue = queue;
        this.queueItems = queueItems;
        this.sessions = sessions;
        this.calls = calls;
        this.outcomes = outcomes;
        this.campaigns = campaigns;
        this.leads = leads;
        this.events = events;
        this.lockDuration = lockDuration;
    }

    // ------------------------------------------------------------------ sessions

    @Transactional
    public SessionView startSession(WorkspaceAccess access, UUID campaignId) {
        campaigns.requireCallable(access, campaignId);
        CallSession session = sessions.save(new CallSession(access.workspaceId(), campaignId, access.userId()));
        return toView(session);
    }

    public SessionView session(WorkspaceAccess access, UUID sessionId) {
        return toView(ownSession(access, sessionId));
    }

    @Transactional
    public SessionView endSession(WorkspaceAccess access, UUID sessionId) {
        CallSession session = ownSession(access, sessionId);
        queue.currentLock(access.workspaceId(), session.getCampaignId(), access.userId())
                .ifPresent(item -> queue.release(access.workspaceId(), item, access.userId(), Duration.ZERO));
        session.end();
        return toView(session);
    }

    /**
     * Returns the lead the rep is currently holding, or claims the next one. Never hands the same
     * lead to two reps at once.
     */
    @Transactional
    public NextLeadResponse next(WorkspaceAccess access, UUID sessionId) {
        CallSession session = activeSession(access, sessionId);
        CampaignView campaign = campaigns.requireCallable(access, session.getCampaignId());
        Optional<UUID> itemId = queue.currentLock(access.workspaceId(), campaign.id(), access.userId())
                .or(() -> queue.claimNext(access.workspaceId(), campaign.id(), access.userId(), lockDuration));
        QueueStats stats = queue.stats(access.workspaceId(), campaign.id());
        if (itemId.isEmpty()) {
            return new NextLeadResponse(null, stats);
        }
        QueueItem item = queueItems.findById(itemId.get()).orElseThrow();
        LeadDetails lead = leads.details(access.workspaceId(), item.getLeadId());
        return new NextLeadResponse(new NextLead(item.getId(), item.getAttempts(), campaign.maxAttempts(), lead,
                lead.bestPhone(), history(access.workspaceId(), lead.id()), stats), stats);
    }

    /** Puts the current lead back without counting an attempt; it becomes callable again in an hour. */
    @Transactional
    public void skip(WorkspaceAccess access, UUID sessionId, UUID queueItemId) {
        activeSession(access, sessionId);
        if (queue.release(access.workspaceId(), queueItemId, access.userId(), Duration.ofHours(1)) == 0) {
            throw new ConflictException("You are not holding this lead");
        }
    }

    // ------------------------------------------------------------------ calls

    @Transactional
    public CallView startCall(WorkspaceAccess access, StartCall cmd) {
        access.require(Permission.MAKE_CALLS);
        if (cmd.leadId() == null) throw new BadRequestException("leadId is required");
        if (!leads.exists(access.workspaceId(), cmd.leadId())) throw new NotFoundException("Lead", cmd.leadId());
        UUID campaignId = null;
        if (cmd.sessionId() != null) {
            campaignId = activeSession(access, cmd.sessionId()).getCampaignId();
        }
        if (cmd.queueItemId() != null) {
            QueueItem item = queueItems.findByIdAndWorkspaceId(cmd.queueItemId(), access.workspaceId())
                    .orElseThrow(() -> new NotFoundException("Queue item", cmd.queueItemId()));
            if (!item.isLockedBy(access.userId(), Instant.now())) {
                throw new ConflictException("This lead is not reserved for you any more. Load the next lead.");
            }
            if (!item.getLeadId().equals(cmd.leadId())) throw new BadRequestException("Queue item does not match lead");
            campaignId = item.getCampaignId();
        }
        String e164 = cmd.phone() == null ? null
                : PhoneNumbers.toE164(cmd.phone(), access.defaultRegion()).orElse(cmd.phone().trim());
        if (leads.isSuppressed(access.workspaceId(), e164)) {
            throw new ConflictException("This number is on the do-not-contact list");
        }
        if (cmd.mode() == CallMode.CLOUD) {
            features.require(access.workspaceId(), com.callforge.platform.Feature.CLOUD_CALLING);
            if (e164 == null || !e164.startsWith("+")) throw new BadRequestException("A valid phone number is required for a cloud call");
        }
        Call call = calls.save(new Call(access.workspaceId(), access.userId(), cmd.leadId(), campaignId,
                cmd.sessionId(), cmd.queueItemId(), e164, cmd.mode() == null ? CallMode.NATIVE : cmd.mode()));
        return toView(call, Map.of());
    }

    @Transactional
    public CallView completeCall(WorkspaceAccess access, UUID callId, CompleteCall cmd) {
        access.require(Permission.MAKE_CALLS);
        Call call = calls.findByIdAndWorkspaceId(callId, access.workspaceId())
                .orElseThrow(() -> new NotFoundException("Call", callId));
        if (!call.getUserId().equals(access.userId())) throw new ForbiddenException("Not your call");
        CallOutcome outcome = outcomes.findByIdAndWorkspaceId(cmd.outcomeId(), access.workspaceId())
                .filter(CallOutcome::isActive)
                .orElseThrow(() -> new BadRequestException("Unknown call outcome"));
        if (call.isCompleted()) {
            // Idempotent retry of the same request (e.g. network glitch on a mobile connection).
            if (Objects.equals(call.getOutcomeId(), outcome.getId())) return toView(call, Map.of(outcome.getId(), outcome));
            throw new ConflictException("This call already has an outcome");
        }
        Instant now = Instant.now();
        Instant callbackAt = cmd.callbackAt();
        if (outcome.isRequiresCallback()) {
            if (callbackAt == null) throw new BadRequestException("A callback time is required for this outcome");
            if (callbackAt.isBefore(now.minus(Duration.ofMinutes(5)))) {
                throw new BadRequestException("The callback time must be in the future");
            }
        }
        if (cmd.durationSeconds() != null && (cmd.durationSeconds() < 0 || cmd.durationSeconds() > 86_400)) {
            throw new BadRequestException("Invalid duration");
        }
        call.complete(outcome.getId(), cmd.notes(), cmd.durationSeconds());

        if (call.getQueueItemId() != null) {
            queueItems.findById(call.getQueueItemId()).ifPresent(item -> applyToQueue(access, item, outcome, callbackAt, now));
        }
        leads.applyCallResult(new CallResult(access.workspaceId(), call.getLeadId(), access.userId(), call.getStartedAt(),
                outcome.isReachedContact(), outcome.getLeadStatus(), outcome.isSuppress(), outcome.isInvalidNumber(),
                call.getPhoneE164(), outcome.isRequiresCallback() ? callbackAt : null));
        String companyName = leads.details(access.workspaceId(), call.getLeadId()).company().name();
        events.publishEvent(new CallCompleted(access.workspaceId(), call.getId(), call.getLeadId(), call.getCampaignId(),
                access.userId(), outcome.getCode(), outcome.isReachedContact(), outcome.isPositive(),
                outcome.isRequiresCallback() ? callbackAt : null, companyName, now));
        return toView(call, Map.of(outcome.getId(), outcome));
    }

    private void applyToQueue(WorkspaceAccess access, QueueItem item, CallOutcome outcome, Instant callbackAt, Instant now) {
        CampaignView campaign = campaigns.byId(access.workspaceId(), item.getCampaignId());
        item.recordAttempt(outcome.getId());
        if (outcome.isFinalOutcome()) {
            item.finish(QueueStatus.DONE);
        } else if (outcome.isRequiresCallback()) {
            // A requested callback is honoured even past the attempt limit, and stays with this rep.
            item.reschedule(callbackAt, access.userId());
        } else if (item.getAttempts() >= campaign.maxAttempts()) {
            item.finish(QueueStatus.EXHAUSTED);
        } else {
            item.reschedule(BusinessDays.add(now, campaign.retryDelayBusinessDays(), ZoneId.of(access.timezone())),
                    item.getAssignedTo());
        }
    }

    public List<CallView> history(UUID workspaceId, UUID leadId) {
        List<Call> list = calls.findTop20ByWorkspaceIdAndLeadIdOrderByStartedAtDesc(workspaceId, leadId);
        Map<UUID, CallOutcome> byId = outcomes.findAllById(list.stream().map(Call::getOutcomeId)
                        .filter(Objects::nonNull).distinct().toList())
                .stream().collect(Collectors.toMap(CallOutcome::getId, Function.identity()));
        return list.stream().map(c -> toView(c, byId)).toList();
    }

    public List<CallView> leadHistory(WorkspaceAccess access, UUID leadId) {
        access.require(Permission.VIEW_DATA);
        if (!leads.exists(access.workspaceId(), leadId)) throw new NotFoundException("Lead", leadId);
        return history(access.workspaceId(), leadId);
    }

    // ------------------------------------------------------------------ queue management

    @Transactional
    public int enqueue(WorkspaceAccess access, UUID campaignId, List<UUID> leadIds, LeadFilter filter) {
        access.require(Permission.MANAGE_CAMPAIGNS);
        campaigns.get(access, campaignId);
        List<UUID> ids = leadIds != null && !leadIds.isEmpty()
                ? leads.filterExisting(access.workspaceId(), leadIds)
                : filter != null ? leads.idsMatching(access, filter) : List.of();
        return ids.isEmpty() ? 0 : queue.enqueue(access.workspaceId(), campaignId, ids);
    }

    /** Enqueue without permission checks, for trusted in-process callers (import). */
    @Transactional
    void enqueueTrusted(UUID workspaceId, UUID campaignId, List<UUID> leadIds) {
        campaigns.byId(workspaceId, campaignId);
        queue.enqueue(workspaceId, campaignId, leadIds);
    }

    @Transactional
    public void removeFromQueue(WorkspaceAccess access, UUID campaignId, UUID leadId) {
        access.require(Permission.MANAGE_CAMPAIGNS);
        campaigns.get(access, campaignId);
        queue.remove(access.workspaceId(), campaignId, leadId);
    }

    public QueueStats queueStats(WorkspaceAccess access, UUID campaignId) {
        campaigns.get(access, campaignId);
        return queue.stats(access.workspaceId(), campaignId);
    }

    // ------------------------------------------------------------------ helpers

    private CallSession ownSession(WorkspaceAccess access, UUID sessionId) {
        CallSession session = sessions.findByIdAndWorkspaceId(sessionId, access.workspaceId())
                .orElseThrow(() -> new NotFoundException("Call session", sessionId));
        if (!session.getUserId().equals(access.userId())) throw new ForbiddenException("Not your call session");
        return session;
    }

    private CallSession activeSession(WorkspaceAccess access, UUID sessionId) {
        CallSession session = ownSession(access, sessionId);
        if (!session.isActive()) throw new ConflictException("This call session has ended");
        return session;
    }

    private SessionView toView(CallSession s) {
        return new SessionView(s.getId(), s.getCampaignId(), s.getStartedAt(), s.getEndedAt(),
                calls.countBySessionIdAndOutcomeIdIsNotNull(s.getId()));
    }

    private static CallView toView(Call c, Map<UUID, CallOutcome> outcomes) {
        CallOutcome o = c.getOutcomeId() == null ? null : outcomes.get(c.getOutcomeId());
        return new CallView(c.getId(), c.getLeadId(), c.getCampaignId(), c.getUserId(),
                c.getPhoneE164() == null ? null : PhoneNumbers.format(c.getPhoneE164()), c.getMode(), c.getStartedAt(),
                c.getEndedAt(), c.getDurationSeconds(), c.getOutcomeId(), o == null ? null : o.getCode(), c.getNotes());
    }

    // ------------------------------------------------------------------ telephony provider (cloud calls)

    /** Looks a call up for the provider's webhook, which has no user session. */
    public java.util.Optional<ProviderCall> providerCall(UUID callId) {
        return jdbc.sql("select id, workspace_id, user_id, phone_e164, mode, started_at, outcome_id, provider_call_sid from calls where id = ?")
                .param(callId)
                .query((rs, i) -> new ProviderCall(rs.getObject("id", UUID.class), rs.getObject("workspace_id", UUID.class),
                        rs.getObject("user_id", UUID.class), rs.getString("phone_e164"), CallMode.valueOf(rs.getString("mode")),
                        rs.getTimestamp("started_at").toInstant(), rs.getObject("outcome_id") != null, rs.getString("provider_call_sid")))
                .optional();
    }

    /** Binds the provider's call to ours; false if it is already bound (a call is dialled once). */
    @Transactional
    public boolean attachProviderCall(UUID callId, String providerCallSid) {
        return jdbc.sql("update calls set provider_call_sid = ?, provider_status = 'initiated' where id = ? and provider_call_sid is null")
                .param(providerCallSid).param(callId).update() == 1;
    }

    private static final java.util.Set<String> FINAL_STATUSES = java.util.Set.of("completed", "busy", "no-answer", "failed", "canceled");

    /** Records a status reported by the provider. A final status is never replaced by an earlier one arriving late. */
    @Transactional
    public void recordProviderStatus(UUID callId, String status, @Nullable Integer durationSeconds) {
        jdbc.sql("""
                        update calls set provider_status = :status,
                               provider_duration_seconds = coalesce(cast(:duration as int), provider_duration_seconds),
                               duration_seconds = case when outcome_id is not null and cast(:duration as int) is not null
                                                       then cast(:duration as int) else duration_seconds end
                         where id = :id and (provider_status is null or provider_status not in (:final))
                        """)
                .param("status", status).param("duration", durationSeconds).param("id", callId).param("final", FINAL_STATUSES)
                .update();
    }
}
