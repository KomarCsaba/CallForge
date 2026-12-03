package com.callforge.automation;

import com.callforge.automation.AutomationModel.Action;
import com.callforge.automation.AutomationModel.RuleView;
import com.callforge.automation.AutomationModel.TriggerType;
import com.callforge.calling.CallCompleted;
import com.callforge.calling.CallingEngine;
import com.callforge.followup.TaskType;
import com.callforge.followup.Tasks;
import com.callforge.lead.LeadCommands.BulkAction;
import com.callforge.lead.LeadCommands.BulkUpdate;
import com.callforge.lead.LeadStatus;
import com.callforge.lead.LeadViews.LeadDetails;
import com.callforge.lead.Leads;
import com.callforge.lead.LeadsAssigned;
import com.callforge.notification.NotificationType;
import com.callforge.notification.Notifications;
import com.callforge.pipeline.DealStageChanged;
import com.callforge.platform.Feature;
import com.callforge.platform.FeatureFlags;
import com.callforge.proposal.ProposalAccepted;
import com.callforge.proposal.ProposalActivity;
import com.callforge.shared.Ids;
import com.callforge.shared.TenantContext;
import com.callforge.workspace.WorkspaceAccess;
import com.callforge.workspace.Workspaces;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Turns domain events into automation runs and executes them.
 *
 * <ul>
 *   <li>Duplicate protection: one run per rule and event ({@code UNIQUE (rule_id, event_key)}),
 *       so a redelivered event does nothing twice.</li>
 *   <li>Loop protection: a rule acts on the same subject (lead) at most once per cooldown; later
 *       runs are recorded as SKIPPED. Actions can cause new events, which could otherwise chain.</li>
 *   <li>Limits: at most {@code max-runs-per-hour} runs per workspace; the rest are SKIPPED.</li>
 *   <li>Retries: a failed run is retried with exponential backoff, then marked FAILED. All actions
 *       of a run share one transaction, so a retry never repeats half of a run.</li>
 * </ul>
 */
@Component
class AutomationEngine {

    private static final Logger log = LoggerFactory.getLogger(AutomationEngine.class);
    private static final Pattern PLACEHOLDER = Pattern.compile("\\{\\{\\s*(\\w+)\\s*}}");

    private final JdbcClient jdbc;
    private final JsonMapper json;
    private final Automations automations;
    private final Workspaces workspaces;
    private final Leads leads;
    private final Tasks tasks;
    private final CallingEngine calling;
    private final Notifications notifications;
    private final TransactionTemplate tx;
    private final FeatureFlags features;
    private final Duration cooldown;
    private final int maxRunsPerHour;
    private final int maxAttempts;
    private final Duration retryBase;

    AutomationEngine(JdbcClient jdbc, JsonMapper json, Automations automations, Workspaces workspaces, Leads leads,
                     Tasks tasks, CallingEngine calling, Notifications notifications, TransactionTemplate tx, FeatureFlags features,
                     @Value("${callforge.automation.cooldown:10m}") Duration cooldown,
                     @Value("${callforge.automation.max-runs-per-hour:500}") int maxRunsPerHour,
                     @Value("${callforge.automation.max-attempts:3}") int maxAttempts,
                     @Value("${callforge.automation.retry-base:30s}") Duration retryBase) {
        this.jdbc = jdbc;
        this.json = json;
        this.automations = automations;
        this.workspaces = workspaces;
        this.leads = leads;
        this.tasks = tasks;
        this.calling = calling;
        this.notifications = notifications;
        this.tx = tx;
        this.features = features;
        this.cooldown = cooldown;
        this.maxRunsPerHour = maxRunsPerHour;
        this.maxAttempts = maxAttempts;
        this.retryBase = retryBase;
    }

    // ------------------------------------------------------------------ triggers

    @ApplicationModuleListener
    void on(CallCompleted e) {
        Map<String, Object> facts = facts("leadId", e.leadId(), "campaignId", e.campaignId(), "actorId", e.userId(),
                "outcomeCode", e.outcomeCode(), "positive", e.positive(), "reachedContact", e.reachedContact(),
                "company", e.companyName());
        trigger(e.workspaceId(), TriggerType.CALL_COMPLETED, "call:" + e.callId(), e.leadId(), facts);
    }

    @ApplicationModuleListener
    void on(DealStageChanged e) {
        Map<String, Object> facts = facts("leadId", e.leadId(), "dealId", e.dealId(), "stageId", e.toStageId(),
                "fromStageId", e.fromStageId(), "status", e.status(), "value", e.value(), "ownerId", e.ownerId(),
                "actorId", e.actorId());
        trigger(e.workspaceId(), TriggerType.DEAL_STAGE_CHANGED, "deal-stage:" + e.changeId(), e.leadId(), facts);
    }

    @ApplicationModuleListener
    void on(ProposalAccepted e) {
        Map<String, Object> facts = facts("leadId", e.leadId(), "proposalId", e.proposalId(), "dealId", e.dealId(),
                "ownerId", e.ownerId(), "netTotal", e.netTotal(), "number", e.number());
        trigger(e.workspaceId(), TriggerType.PROPOSAL_ACCEPTED, "proposal-accepted:" + e.proposalId(), e.leadId(), facts);
    }

    @ApplicationModuleListener
    void on(ProposalActivity e) {
        TriggerType type = switch (e.status()) {
            case VIEWED -> TriggerType.PROPOSAL_VIEWED;
            case REJECTED -> TriggerType.PROPOSAL_REJECTED;
            default -> null;
        };
        if (type == null) return;
        Map<String, Object> facts = facts("leadId", e.leadId(), "proposalId", e.proposalId(), "dealId", e.dealId(),
                "ownerId", e.ownerId(), "number", e.number());
        trigger(e.workspaceId(), type, type.name().toLowerCase() + ":" + e.proposalId(), e.leadId(), facts);
    }

    @ApplicationModuleListener
    void on(LeadsAssigned e) {
        Map<String, Object> facts = facts("leadId", e.leadId(), "ownerId", e.ownerId(), "actorId", e.assignedBy(),
                "count", e.count(), "company", e.companyName());
        trigger(e.workspaceId(), TriggerType.LEADS_ASSIGNED,
                "leads-assigned:" + e.ownerId() + ":" + (e.leadId() != null ? e.leadId() : Ids.newId()), e.leadId(), facts);
    }

    /** Matches the workspace's enabled rules for a trigger and records a run for each match. */
    void trigger(UUID workspaceId, TriggerType trigger, String eventKey, @Nullable UUID subjectId, Map<String, Object> facts) {
        List<RuleView> rules = jdbc.sql("select * from automation_rules where workspace_id = ? and trigger_type = ? and enabled")
                .param(workspaceId).param(trigger.name()).query(automations::rule).list();
        if (rules.isEmpty() || !features.isEnabled(workspaceId, Feature.AUTOMATIONS)) return;
        enrich(workspaceId, facts);
        for (RuleView rule : rules) {
            if (!Conditions.failing(rule.conditions(), facts).isEmpty()) continue;
            String skip = skipReason(workspaceId, rule.id(), subjectId);
            jdbc.sql("""
                            insert into automation_runs (id, workspace_id, rule_id, trigger_type, event_key, subject_id, facts, status,
                                                         skip_reason, next_attempt_at, created_at, finished_at)
                            values (?, ?, ?, ?, ?, ?, cast(? as jsonb), ?, ?, ?, now(), ?)
                            on conflict (rule_id, event_key) do nothing""")
                    .param(Ids.newId()).param(workspaceId).param(rule.id()).param(trigger.name()).param(eventKey).param(subjectId)
                    .param(json.writeValueAsString(facts)).param(skip == null ? "QUEUED" : "SKIPPED").param(skip)
                    .param(skip == null ? Timestamp.from(Instant.now()) : null).param(skip == null ? null : Timestamp.from(Instant.now()))
                    .update();
        }
    }

    private @Nullable String skipReason(UUID workspaceId, UUID ruleId, @Nullable UUID subjectId) {
        long lastHour = jdbc.sql("select count(*) from automation_runs where workspace_id = ? and status <> 'SKIPPED' and created_at > ?")
                .param(workspaceId).param(Timestamp.from(Instant.now().minus(Duration.ofHours(1)))).query(Long.class).single();
        if (lastHour >= maxRunsPerHour) return "RATE_LIMIT";
        if (subjectId != null && !cooldown.isZero()) {
            boolean recent = jdbc.sql("""
                            select exists (select 1 from automation_runs where rule_id = ? and subject_id = ?
                                           and status <> 'SKIPPED' and created_at > ?)""")
                    .param(ruleId).param(subjectId).param(Timestamp.from(Instant.now().minus(cooldown)))
                    .query(Boolean.class).single();
            if (recent) return "LOOP_PROTECTION";
        }
        return null;
    }

    /** Adds the lead's owner, status and company name, which several conditions and actions refer to. */
    private void enrich(UUID workspaceId, Map<String, Object> facts) {
        Object leadId = facts.get("leadId");
        if (leadId == null) return;
        try {
            LeadDetails lead = leads.details(workspaceId, UUID.fromString(leadId.toString()));
            if (facts.get("ownerId") == null && lead.ownerId() != null) facts.put("ownerId", lead.ownerId().toString());
            facts.put("leadStatus", lead.status().name());
            if (facts.get("company") == null) facts.put("company", lead.company().name());
        } catch (RuntimeException e) {
            log.debug("Lead {} not found while enriching automation facts", leadId);
        }
    }

    // ------------------------------------------------------------------ worker

    private record Claimed(UUID id, UUID workspaceId, UUID ruleId, int attempts, Map<String, Object> facts) {
    }

    /** Claims due runs (several instances may run this) and executes each in its own transaction. */
    @Scheduled(fixedDelayString = "${callforge.automation.poll-interval:2s}", initialDelayString = "5s")
    public int processDueRuns() {
        List<Claimed> claimed = tx.execute(s -> jdbc.sql("""
                        update automation_runs set status = 'RUNNING', attempts = attempts + 1, started_at = now()
                        where id in (select id from automation_runs
                                     where (status in ('QUEUED', 'RETRYING') and next_attempt_at <= now())
                                        or (status = 'RUNNING' and started_at < now() - interval '5 minutes')
                                     order by next_attempt_at nulls first limit 20 for update skip locked)
                        returning id, workspace_id, rule_id, attempts, facts""")
                .query((rs, n) -> new Claimed(rs.getObject("id", UUID.class), rs.getObject("workspace_id", UUID.class),
                        rs.getObject("rule_id", UUID.class), rs.getInt("attempts"), json.readValue(rs.getString("facts"), Automations.FACTS)))
                .list());
        if (claimed == null) return 0;
        claimed.forEach(this::execute);
        return claimed.size();
    }

    private void execute(Claimed run) {
        try {
            List<String> result = TenantContext.callAs(run.workspaceId(), () -> tx.execute(s -> {
                RuleView rule = jdbc.sql("select * from automation_rules where id = ?").param(run.ruleId())
                        .query(automations::rule).single();
                WorkspaceAccess access = workspaces.access(run.workspaceId(), rule.createdBy())
                        .orElseThrow(() -> new IllegalStateException("The rule's owner is no longer a member of the workspace"));
                List<String> outcomes = new ArrayList<>();
                for (Action action : rule.actions()) outcomes.add(perform(access, rule, action, run.facts()));
                return outcomes;
            }));
            tx.executeWithoutResult(s -> {
                jdbc.sql("update automation_runs set status = 'SUCCEEDED', result = cast(? as jsonb), error = null, finished_at = now(), next_attempt_at = null where id = ?")
                        .param(json.writeValueAsString(result)).param(run.id()).update();
                jdbc.sql("update automation_rules set run_count = run_count + 1, last_run_at = now() where id = ?").param(run.ruleId()).update();
            });
        } catch (RuntimeException e) {
            String message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            boolean retry = run.attempts() < maxAttempts;
            Instant next = Instant.now().plus(retryBase.multipliedBy(1L << Math.min(10, run.attempts() - 1)));
            log.info("Automation run {} failed (attempt {}): {}", run.id(), run.attempts(), message);
            tx.executeWithoutResult(s -> {
                jdbc.sql("update automation_runs set status = ?, error = ?, next_attempt_at = ?, finished_at = ? where id = ?")
                        .param(retry ? "RETRYING" : "FAILED").param(message.length() > 2000 ? message.substring(0, 2000) : message)
                        .param(retry ? Timestamp.from(next) : null).param(retry ? null : Timestamp.from(Instant.now()))
                        .param(run.id()).update();
                if (!retry) {
                    jdbc.sql("update automation_rules set failure_count = failure_count + 1, last_run_at = now() where id = ?")
                            .param(run.ruleId()).update();
                }
            });
        }
    }

    // ------------------------------------------------------------------ actions

    private String perform(WorkspaceAccess access, RuleView rule, Action action, Map<String, Object> facts) {
        Map<String, String> p = action.params() == null ? Map.of() : action.params();
        return switch (action.type()) {
            case CREATE_TASK -> {
                UUID lead = requireLead(facts);
                String title = render(p.get("title"), facts);
                TaskType type = TaskType.valueOf(p.getOrDefault("taskType", TaskType.FOLLOW_UP.name()));
                Instant due = Instant.now().plus(Duration.ofHours(Automations.intParam(p, "dueInHours", 24)));
                UUID assignee = person(p.getOrDefault("assignee", "owner"), facts, access);
                tasks.create(access, lead, type, title, due, assignee);
                yield "Task created: " + title;
            }
            case SET_LEAD_STATUS -> {
                LeadStatus status = LeadStatus.valueOf(p.get("status"));
                leads.bulkUpdate(access, new BulkUpdate(List.of(requireLead(facts)), BulkAction.SET_STATUS, null, status, null));
                yield "Lead status set to " + status;
            }
            case SET_LEAD_PRIORITY -> {
                int priority = Automations.intParam(p, "priority", 1);
                leads.bulkUpdate(access, new BulkUpdate(List.of(requireLead(facts)), BulkAction.SET_PRIORITY, null, null, priority));
                yield "Lead priority set to " + priority;
            }
            case ADD_TO_CAMPAIGN -> {
                int added = calling.enqueue(access, UUID.fromString(p.get("campaignId")), List.of(requireLead(facts)), null);
                yield added > 0 ? "Lead added to campaign" : "Lead already in campaign";
            }
            case NOTIFY -> {
                UUID recipient = person(p.getOrDefault("recipient", "owner"), facts, access);
                Object lead = facts.get("leadId");
                notifications.notify(access.workspaceId(), recipient, NotificationType.AUTOMATION,
                        Map.of("rule", rule.name(), "message", render(p.get("message"), facts)),
                        lead == null ? null : "/leads/" + lead, "automation", rule.id(), null);
                yield "Notified " + recipient;
            }
        };
    }

    /** "owner" (lead or deal owner, else the rule owner), "actor" (who caused the event) or a user id. */
    private static UUID person(String who, Map<String, Object> facts, WorkspaceAccess access) {
        Object value = switch (who) {
            case "owner" -> facts.get("ownerId");
            case "actor" -> facts.get("actorId");
            default -> who;
        };
        return value == null ? access.userId() : UUID.fromString(value.toString());
    }

    private static UUID requireLead(Map<String, Object> facts) {
        Object lead = facts.get("leadId");
        if (lead == null) throw new IllegalStateException("This event has no single lead to act on");
        return UUID.fromString(lead.toString());
    }

    static String render(@Nullable String template, Map<String, Object> facts) {
        if (template == null) return "";
        Matcher m = PLACEHOLDER.matcher(template);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            Object v = facts.get(m.group(1));
            m.appendReplacement(out, Matcher.quoteReplacement(v == null ? "" : v.toString()));
        }
        m.appendTail(out);
        return out.toString().trim();
    }

    /** Builds a facts map from key/value pairs, as strings (null values are kept out). */
    private static Map<String, Object> facts(Object... pairs) {
        Map<String, Object> facts = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            Object v = pairs[i + 1];
            if (v != null) facts.put((String) pairs[i], v instanceof Boolean || v instanceof Number ? v : v.toString());
        }
        return facts;
    }
}
