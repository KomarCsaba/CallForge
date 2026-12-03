package com.callforge.notification;

import com.callforge.calling.CallCompleted;
import com.callforge.followup.TaskAssigned;
import com.callforge.followup.TaskDue;
import com.callforge.identity.UserAccounts;
import com.callforge.identity.UserSummary;
import com.callforge.lead.LeadsAssigned;
import com.callforge.proposal.ProposalActivity;
import com.callforge.shared.Ids;
import com.callforge.shared.Page;
import com.callforge.workspace.MemberAdded;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Creates notifications from other modules' events and serves the user's notification list. */
@Service
@Transactional(readOnly = true)
public class Notifications {

    /** Only notifications of workspaces the user still belongs to are shown. */
    private static final String VISIBLE = """
            n.user_id = :user and exists (select 1 from workspace_members m
                                          where m.workspace_id = n.workspace_id and m.user_id = n.user_id)""";
    private static final TypeReference<Map<String, Object>> PARAMS = new TypeReference<>() {
    };

    private final JdbcClient jdbc;
    private final JsonMapper json;
    private final UserAccounts users;
    private final NotificationHub hub;

    Notifications(JdbcClient jdbc, JsonMapper json, UserAccounts users, NotificationHub hub) {
        this.jdbc = jdbc;
        this.json = json;
        this.users = users;
        this.hub = hub;
    }

    // ------------------------------------------------------------------ reading

    public Page<NotificationView> list(UUID userId, boolean unreadOnly, int page, int size) {
        String where = VISIBLE + (unreadOnly ? " and n.read_at is null" : "");
        long total = jdbc.sql("select count(*) from notifications n where " + where).param("user", userId)
                .query(Long.class).single();
        List<NotificationView> items = jdbc.sql("select n.* from notifications n where " + where
                        + " order by n.created_at desc, n.id desc limit :limit offset :offset")
                .param("user", userId).param("limit", size).param("offset", (long) page * size)
                .query(this::row).list();
        return new Page<>(items, total, page, size);
    }

    public long unreadCount(UUID userId) {
        return jdbc.sql("select count(*) from notifications n where " + VISIBLE + " and n.read_at is null")
                .param("user", userId).query(Long.class).single();
    }

    @Transactional
    public void markRead(UUID userId, UUID id) {
        jdbc.sql("update notifications set read_at = now() where id = ? and user_id = ? and read_at is null")
                .param(id).param(userId).update();
    }

    @Transactional
    public int markAllRead(UUID userId) {
        return jdbc.sql("update notifications set read_at = now() where user_id = ? and read_at is null").param(userId).update();
    }

    // ------------------------------------------------------------------ creating

    /** Stores a notification and pushes it to the user's open streams once the transaction commits. */
    @Transactional
    public void notify(UUID workspaceId, UUID userId, NotificationType type, Map<String, ?> params, @Nullable String link,
                       @Nullable String entityType, @Nullable UUID entityId, @Nullable String dedupeKey) {
        UUID id = Ids.newId();
        Instant now = Instant.now();
        int inserted = jdbc.sql("""
                        insert into notifications (id, workspace_id, user_id, type, params, link, entity_type, entity_id, dedupe_key, created_at)
                        values (?, ?, ?, ?, cast(? as jsonb), ?, ?, ?, ?, ?)
                        on conflict (user_id, dedupe_key) where dedupe_key is not null do nothing""")
                .param(id).param(workspaceId).param(userId).param(type.name()).param(json.writeValueAsString(params))
                .param(link).param(entityType).param(entityId).param(dedupeKey).param(Timestamp.from(now))
                .update();
        if (inserted == 1) {
            hub.publishNotification(userId, new NotificationView(id, workspaceId, type, Map.copyOf(params), link, entityType,
                    entityId, null, now));
        }
    }

    @ApplicationModuleListener
    void on(TaskAssigned e) {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("title", e.title());
        params.put("dueAt", e.dueAt().toString());
        params.put("by", name(e.assignedBy()));
        notify(e.workspaceId(), e.assignedTo(), NotificationType.TASK_ASSIGNED, params,
                e.leadId() == null ? "/tasks" : "/leads/" + e.leadId(), "task", e.taskId(), null);
    }

    @ApplicationModuleListener
    void on(TaskDue e) {
        notify(e.workspaceId(), e.assignedTo(), NotificationType.TASK_DUE,
                Map.of("title", e.title(), "dueAt", e.dueAt().toString()),
                e.leadId() == null ? "/tasks" : "/leads/" + e.leadId(), "task", e.taskId(), "task-due:" + e.taskId());
    }

    @ApplicationModuleListener
    void on(LeadsAssigned e) {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("count", e.count());
        params.put("by", name(e.assignedBy()));
        if (e.companyName() != null) params.put("company", e.companyName());
        notify(e.workspaceId(), e.ownerId(), NotificationType.LEADS_ASSIGNED, params,
                e.leadId() != null ? "/leads/" + e.leadId() : "/leads", "lead", e.leadId(), null);
    }

    @ApplicationModuleListener
    void on(ProposalActivity e) {
        if (e.ownerId() == null) return;
        NotificationType type = switch (e.status()) {
            case VIEWED -> NotificationType.PROPOSAL_VIEWED;
            case ACCEPTED -> NotificationType.PROPOSAL_ACCEPTED;
            case REJECTED -> NotificationType.PROPOSAL_REJECTED;
            default -> null;
        };
        if (type == null) return;
        notify(e.workspaceId(), e.ownerId(), type, Map.of("number", e.number(), "title", e.title()),
                "/proposals/" + e.proposalId(), "proposal", e.proposalId(),
                type == NotificationType.PROPOSAL_VIEWED ? "proposal-viewed:" + e.proposalId() : null);
    }

    @ApplicationModuleListener
    void on(MemberAdded e) {
        notify(e.workspaceId(), e.userId(), NotificationType.MEMBER_ADDED,
                Map.of("workspace", e.workspaceName(), "role", e.role().name(), "by", name(e.addedBy())),
                "/dashboard", "workspace", e.workspaceId(), null);
    }

    /** Not stored: tells open dashboards of the workspace to refresh. */
    @ApplicationModuleListener
    void on(CallCompleted e) {
        hub.publishActivity(e.workspaceId(), "calls");
    }

    private String name(UUID userId) {
        return users.findById(userId).map(UserSummary::fullName).orElse("");
    }

    private NotificationView row(ResultSet rs, int n) throws SQLException {
        Timestamp read = rs.getTimestamp("read_at");
        return new NotificationView(rs.getObject("id", UUID.class), rs.getObject("workspace_id", UUID.class),
                NotificationType.valueOf(rs.getString("type")), json.readValue(rs.getString("params"), PARAMS),
                rs.getString("link"), rs.getString("entity_type"), rs.getObject("entity_id", UUID.class),
                read == null ? null : read.toInstant(), rs.getTimestamp("created_at").toInstant());
    }
}
