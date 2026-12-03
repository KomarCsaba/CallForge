package com.callforge.automation;

import com.callforge.automation.AutomationModel.Action;
import com.callforge.automation.AutomationModel.Condition;
import com.callforge.automation.AutomationModel.RuleView;
import com.callforge.automation.AutomationModel.RunStatus;
import com.callforge.automation.AutomationModel.RunView;
import com.callforge.automation.AutomationModel.SaveRule;
import com.callforge.automation.AutomationModel.TestRequest;
import com.callforge.automation.AutomationModel.TestResult;
import com.callforge.automation.AutomationModel.TriggerType;
import com.callforge.campaign.Campaigns;
import com.callforge.followup.TaskType;
import com.callforge.lead.LeadStatus;
import com.callforge.shared.AuditEvent;
import com.callforge.shared.BadRequestException;
import com.callforge.shared.ConflictException;
import com.callforge.shared.Ids;
import com.callforge.shared.NotFoundException;
import com.callforge.shared.Page;
import com.callforge.platform.Feature;
import com.callforge.platform.FeatureFlags;
import com.callforge.workspace.Permission;
import com.callforge.workspace.WorkspaceAccess;
import com.callforge.workspace.Workspaces;
import org.jspecify.annotations.Nullable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Rule management and run history (public API of the automation module). */
@Service
@Transactional(readOnly = true)
public class Automations {

    static final TypeReference<List<Condition>> CONDITIONS = new TypeReference<>() {
    };
    static final TypeReference<List<Action>> ACTIONS = new TypeReference<>() {
    };
    static final TypeReference<Map<String, Object>> FACTS = new TypeReference<>() {
    };
    static final TypeReference<List<String>> RESULT = new TypeReference<>() {
    };

    private final JdbcClient jdbc;
    private final JsonMapper json;
    private final Workspaces workspaces;
    private final Campaigns campaigns;
    private final ApplicationEventPublisher events;
    private final FeatureFlags features;

    Automations(JdbcClient jdbc, JsonMapper json, Workspaces workspaces, Campaigns campaigns, ApplicationEventPublisher events,
                FeatureFlags features) {
        this.features = features;
        this.jdbc = jdbc;
        this.json = json;
        this.workspaces = workspaces;
        this.campaigns = campaigns;
        this.events = events;
    }

    public List<RuleView> list(WorkspaceAccess access) {
        access.require(Permission.VIEW_TEAM_STATS);
        return jdbc.sql("select * from automation_rules where workspace_id = ? order by created_at")
                .param(access.workspaceId()).query(this::rule).list();
    }

    public RuleView get(WorkspaceAccess access, UUID id) {
        access.require(Permission.VIEW_TEAM_STATS);
        return load(access.workspaceId(), id);
    }

    @Transactional
    public RuleView create(WorkspaceAccess access, SaveRule cmd) {
        access.require(Permission.MANAGE_AUTOMATIONS);
        features.require(access.workspaceId(), Feature.AUTOMATIONS);
        validate(access, cmd);
        UUID id = Ids.newId();
        Timestamp now = Timestamp.from(Instant.now());
        jdbc.sql("""
                        insert into automation_rules (id, workspace_id, name, description, enabled, trigger_type, conditions, actions,
                                                      created_by, created_at, updated_at)
                        values (?, ?, ?, ?, ?, ?, cast(? as jsonb), cast(? as jsonb), ?, ?, ?)""")
                .param(id).param(access.workspaceId()).param(cmd.name().trim()).param(cmd.description()).param(cmd.enabled())
                .param(cmd.trigger().name()).param(json.writeValueAsString(cmd.conditions() == null ? List.of() : cmd.conditions()))
                .param(json.writeValueAsString(cmd.actions())).param(access.userId()).param(now).param(now)
                .update();
        audit(access, "automation.created", id, cmd.name());
        return load(access.workspaceId(), id);
    }

    /** Saving a rule makes the saving member its owner: actions then run with their permissions. */
    @Transactional
    public RuleView update(WorkspaceAccess access, UUID id, SaveRule cmd) {
        access.require(Permission.MANAGE_AUTOMATIONS);
        RuleView current = load(access.workspaceId(), id);
        if (cmd.version() != null && cmd.version() != current.version()) {
            throw new ConflictException("The rule was changed by someone else. Reload and try again.");
        }
        validate(access, cmd);
        jdbc.sql("""
                        update automation_rules set name = ?, description = ?, enabled = ?, trigger_type = ?,
                          conditions = cast(? as jsonb), actions = cast(? as jsonb), created_by = ?, updated_at = ?, version = version + 1
                        where id = ? and workspace_id = ?""")
                .param(cmd.name().trim()).param(cmd.description()).param(cmd.enabled()).param(cmd.trigger().name())
                .param(json.writeValueAsString(cmd.conditions() == null ? List.of() : cmd.conditions()))
                .param(json.writeValueAsString(cmd.actions())).param(access.userId()).param(Timestamp.from(Instant.now()))
                .param(id).param(access.workspaceId())
                .update();
        audit(access, "automation.updated", id, cmd.name());
        return load(access.workspaceId(), id);
    }

    @Transactional
    public RuleView setEnabled(WorkspaceAccess access, UUID id, boolean enabled) {
        access.require(Permission.MANAGE_AUTOMATIONS);
        RuleView rule = load(access.workspaceId(), id);
        jdbc.sql("update automation_rules set enabled = ?, updated_at = now(), version = version + 1 where id = ? and workspace_id = ?")
                .param(enabled).param(id).param(access.workspaceId()).update();
        audit(access, enabled ? "automation.enabled" : "automation.disabled", id, rule.name());
        return load(access.workspaceId(), id);
    }

    @Transactional
    public void delete(WorkspaceAccess access, UUID id) {
        access.require(Permission.MANAGE_AUTOMATIONS);
        RuleView rule = load(access.workspaceId(), id);
        jdbc.sql("delete from automation_rules where id = ? and workspace_id = ?").param(id).param(access.workspaceId()).update();
        audit(access, "automation.deleted", id, rule.name());
    }

    public Page<RunView> runs(WorkspaceAccess access, @Nullable UUID ruleId, @Nullable RunStatus status, int page, int size) {
        access.require(Permission.VIEW_TEAM_STATS);
        String where = " where r.workspace_id = :ws"
                + (ruleId != null ? " and r.rule_id = :rule" : "")
                + (status != null ? " and r.status = :status" : "");
        var count = jdbc.sql("select count(*) from automation_runs r" + where).param("ws", access.workspaceId());
        var select = jdbc.sql("select r.*, a.name as rule_name from automation_runs r join automation_rules a on a.id = r.rule_id"
                + where + " order by r.created_at desc, r.id desc limit :limit offset :offset")
                .param("ws", access.workspaceId()).param("limit", size).param("offset", (long) page * size);
        if (ruleId != null) {
            count = count.param("rule", ruleId);
            select = select.param("rule", ruleId);
        }
        if (status != null) {
            count = count.param("status", status.name());
            select = select.param("status", status.name());
        }
        return new Page<>(select.query(this::run).list(), count.query(Long.class).single(), page, size);
    }

    /** Queues a failed run again. */
    @Transactional
    public void retry(WorkspaceAccess access, UUID runId) {
        access.require(Permission.MANAGE_AUTOMATIONS);
        int updated = jdbc.sql("""
                        update automation_runs set status = 'QUEUED', next_attempt_at = now(), error = null, finished_at = null
                        where id = ? and workspace_id = ? and status = 'FAILED'""")
                .param(runId).param(access.workspaceId()).update();
        if (updated == 0) throw new ConflictException("Only failed runs can be retried");
    }

    public TestResult test(WorkspaceAccess access, TestRequest request) {
        access.require(Permission.VIEW_TEAM_STATS);
        List<Condition> failed = Conditions.failing(request.conditions() == null ? List.of() : request.conditions(),
                request.facts() == null ? Map.of() : request.facts());
        return new TestResult(failed.isEmpty(), failed.stream().map(c -> c.field() + " " + c.op() + " " + c.value()).toList());
    }

    // ------------------------------------------------------------------ validation

    private void validate(WorkspaceAccess access, SaveRule cmd) {
        for (Condition c : cmd.conditions() == null ? List.<Condition>of() : cmd.conditions()) {
            if (!cmd.trigger().fields.contains(c.field())) {
                throw new BadRequestException("Unknown field for " + cmd.trigger() + ": " + c.field());
            }
        }
        for (Action a : cmd.actions()) {
            Map<String, String> p = a.params() == null ? Map.of() : a.params();
            switch (a.type()) {
                case CREATE_TASK -> {
                    require(p, "title");
                    if (p.containsKey("taskType")) enumValue(TaskType.class, p.get("taskType"), "taskType");
                    int hours = intParam(p, "dueInHours", 24);
                    if (hours < 0 || hours > 24 * 365) throw new BadRequestException("dueInHours must be between 0 and 8760");
                    member(access, p.getOrDefault("assignee", "owner"), "assignee");
                }
                case SET_LEAD_STATUS -> enumValue(LeadStatus.class, require(p, "status"), "status");
                case SET_LEAD_PRIORITY -> {
                    int priority = intParam(p, "priority", -1);
                    if (priority < 0 || priority > 3) throw new BadRequestException("priority must be 0–3");
                }
                case ADD_TO_CAMPAIGN -> campaigns.get(access, uuid(require(p, "campaignId"), "campaignId"));
                case NOTIFY -> {
                    require(p, "message");
                    member(access, p.getOrDefault("recipient", "owner"), "recipient");
                }
            }
        }
    }

    private void member(WorkspaceAccess access, String who, String param) {
        if ("owner".equals(who) || "actor".equals(who)) return;
        if (!workspaces.isMember(access.workspaceId(), uuid(who, param))) {
            throw new BadRequestException(param + " is not a member of this workspace");
        }
    }

    private static String require(Map<String, String> p, String key) {
        String v = p.get(key);
        if (v == null || v.isBlank()) throw new BadRequestException("Missing parameter: " + key);
        return v;
    }

    static int intParam(Map<String, String> p, String key, int fallback) {
        String v = p.get(key);
        if (v == null || v.isBlank()) return fallback;
        try {
            return Integer.parseInt(v.trim());
        } catch (NumberFormatException e) {
            throw new BadRequestException(key + " must be a whole number");
        }
    }

    private static UUID uuid(String v, String key) {
        try {
            return UUID.fromString(v);
        } catch (IllegalArgumentException e) {
            throw new BadRequestException(key + " must be an id");
        }
    }

    private static <E extends Enum<E>> E enumValue(Class<E> type, String v, String key) {
        try {
            return Enum.valueOf(type, v);
        } catch (IllegalArgumentException e) {
            throw new BadRequestException("Invalid " + key + ": " + v);
        }
    }

    // ------------------------------------------------------------------ mapping

    private RuleView load(UUID workspaceId, UUID id) {
        return jdbc.sql("select * from automation_rules where id = ? and workspace_id = ?").param(id).param(workspaceId)
                .query(this::rule).optional().orElseThrow(() -> new NotFoundException("Automation", id));
    }

    RuleView rule(ResultSet rs, int n) throws SQLException {
        Timestamp last = rs.getTimestamp("last_run_at");
        return new RuleView(rs.getObject("id", UUID.class), rs.getString("name"), rs.getString("description"),
                rs.getBoolean("enabled"), TriggerType.valueOf(rs.getString("trigger_type")),
                json.readValue(rs.getString("conditions"), CONDITIONS), json.readValue(rs.getString("actions"), ACTIONS),
                rs.getObject("created_by", UUID.class), rs.getInt("run_count"), rs.getInt("failure_count"),
                last == null ? null : last.toInstant(), rs.getTimestamp("updated_at").toInstant(), rs.getLong("version"));
    }

    private RunView run(ResultSet rs, int n) throws SQLException {
        Timestamp next = rs.getTimestamp("next_attempt_at");
        Timestamp finished = rs.getTimestamp("finished_at");
        String result = rs.getString("result");
        return new RunView(rs.getObject("id", UUID.class), rs.getObject("rule_id", UUID.class), rs.getString("rule_name"),
                TriggerType.valueOf(rs.getString("trigger_type")), rs.getObject("subject_id", UUID.class),
                json.readValue(rs.getString("facts"), FACTS), RunStatus.valueOf(rs.getString("status")),
                rs.getString("skip_reason"), rs.getInt("attempts"), next == null ? null : next.toInstant(),
                rs.getString("error"), result == null ? null : json.readValue(result, RESULT),
                rs.getTimestamp("created_at").toInstant(), finished == null ? null : finished.toInstant());
    }

    private void audit(WorkspaceAccess access, String action, UUID id, String name) {
        events.publishEvent(AuditEvent.workspace(access.workspaceId(), access.userId(), action, "automation", id, Map.of("name", name)));
    }
}
