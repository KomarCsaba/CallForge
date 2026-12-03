package com.callforge.platform;

import com.callforge.identity.PlatformOperators;
import com.callforge.identity.UserAccounts;
import com.callforge.shared.AuditEvent;
import com.callforge.shared.BadRequestException;
import com.callforge.shared.NotFoundException;
import com.callforge.shared.Page;
import com.callforge.workspace.MemberSummary;
import com.callforge.workspace.Workspaces;
import org.jspecify.annotations.Nullable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.lang.management.ManagementFactory;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.callforge.platform.SupportTickets.instant;

/**
 * Read models and actions of the operator console. Only aggregates and account data are exposed;
 * opening a workspace's details is itself recorded in that workspace's audit log.
 */
@Service
class PlatformAdmin {

    record DailyCount(LocalDate day, long count) {
    }

    record Overview(long workspaces, long activeWorkspaces30d, long suspendedWorkspaces, long users, long disabledUsers,
                    long signups30d, long callsToday, long calls30d, long leads, long openTickets,
                    List<DailyCount> signupsByDay, List<DailyCount> callsByDay) {
    }

    record WorkspaceRow(UUID id, String name, Instant createdAt, @Nullable Instant suspendedAt, @Nullable String suspendedReason,
                        @Nullable String ownerEmail, long members, long leads, long calls30d, @Nullable Instant lastCallAt) {
    }

    record WorkspaceDetails(WorkspaceRow workspace, List<MemberSummary> members, Map<Feature, Boolean> features,
                            Map<Feature, Boolean> overrides, long automationRules, long proposals, long openTickets) {
    }

    record UserRow(UUID id, String email, String fullName, Instant createdAt, @Nullable Instant disabledAt,
                   @Nullable String disabledReason, boolean twoFactor, long workspaces, @Nullable Instant lastLoginAt,
                   boolean operator) {
    }

    record Health(String status, long databaseLatencyMs, String schemaVersion, Duration uptime, long heapUsedMb, long heapMaxMb,
                  int processors, long pendingEvents, long failedEvents, long automationQueue, long automationFailed24h,
                  long activeSessions, long lockedLogins, long openTickets, Instant checkedAt) {
    }

    record OperatorAction(UUID id, @Nullable String operatorEmail, String action, @Nullable String entityType,
                          @Nullable UUID entityId, @Nullable String workspaceName, @Nullable String detail, Instant createdAt) {
    }

    private final JdbcClient jdbc;
    private final Workspaces workspaces;
    private final UserAccounts accounts;
    private final PlatformOperators operators;
    private final FeatureFlags features;
    private final ApplicationEventPublisher events;

    PlatformAdmin(JdbcClient jdbc, Workspaces workspaces, UserAccounts accounts, PlatformOperators operators,
                  FeatureFlags features, ApplicationEventPublisher events) {
        this.jdbc = jdbc;
        this.workspaces = workspaces;
        this.accounts = accounts;
        this.operators = operators;
        this.features = features;
        this.events = events;
    }

    Overview overview() {
        return jdbc.sql("""
                        select (select count(*) from workspaces) as workspaces,
                               (select count(distinct workspace_id) from calls where started_at > now() - interval '30 days') as active,
                               (select count(*) from workspaces where suspended_at is not null) as suspended,
                               (select count(*) from users) as users,
                               (select count(*) from users where disabled_at is not null) as disabled,
                               (select count(*) from users where created_at > now() - interval '30 days') as signups,
                               (select count(*) from calls where started_at >= date_trunc('day', now())) as calls_today,
                               (select count(*) from calls where started_at > now() - interval '30 days') as calls30,
                               (select count(*) from leads) as leads,
                               (select count(*) from support_tickets where status <> 'RESOLVED') as tickets""")
                .query((rs, n) -> new Overview(rs.getLong("workspaces"), rs.getLong("active"), rs.getLong("suspended"),
                        rs.getLong("users"), rs.getLong("disabled"), rs.getLong("signups"), rs.getLong("calls_today"),
                        rs.getLong("calls30"), rs.getLong("leads"), rs.getLong("tickets"),
                        daily("users", "created_at"), daily("calls", "started_at")))
                .single();
    }

    private List<DailyCount> daily(String table, String column) {
        // table and column are constants of this class, never user input
        return jdbc.sql("""
                        select d::date as day, (select count(*) from %s where %s >= d and %s < d + interval '1 day') as n
                        from generate_series(date_trunc('day', now()) - interval '29 days', date_trunc('day', now()), interval '1 day') d
                        order by d""".formatted(table, column, column))
                .query((rs, n) -> new DailyCount(rs.getObject("day", LocalDate.class), rs.getLong("n"))).list();
    }

    private static final String WORKSPACE_ROWS = """
            select w.id, w.name, w.created_at, w.suspended_at, w.suspended_reason,
                   (select u.email from workspace_members m join users u on u.id = m.user_id
                     where m.workspace_id = w.id and m.role = 'OWNER' order by m.joined_at limit 1) as owner_email,
                   (select count(*) from workspace_members m where m.workspace_id = w.id) as members,
                   (select count(*) from leads l where l.workspace_id = w.id) as leads,
                   (select count(*) from calls c where c.workspace_id = w.id and c.started_at > now() - interval '30 days') as calls30,
                   (select max(c.started_at) from calls c where c.workspace_id = w.id) as last_call
            from workspaces w""";

    Page<WorkspaceRow> workspaces(@Nullable String query, @Nullable Boolean suspended, int page, int size) {
        String where = " " + """
                 where (cast(? as text) is null or w.name ilike ? or exists (select 1 from workspace_members m join users u on u.id = m.user_id
                                                   where m.workspace_id = w.id and u.email ilike ?))
                   and (cast(? as boolean) is null or (w.suspended_at is not null) = ?)""";
        String like = query == null || query.isBlank() ? null : "%" + query.trim().replace("%", "\\%") + "%";
        List<WorkspaceRow> rows = jdbc.sql(WORKSPACE_ROWS + where + " order by w.created_at desc limit ? offset ?")
                .param(like).param(like).param(like).param(suspended).param(suspended).param(size).param(page * size)
                .query(PlatformAdmin::workspaceRow).list();
        long total = jdbc.sql("select count(*) from workspaces w" + where)
                .param(like).param(like).param(like).param(suspended).param(suspended).query(Long.class).single();
        return new Page<>(rows, total, page, size);
    }

    WorkspaceDetails workspace(UUID id, UUID operatorId) {
        WorkspaceRow row = jdbc.sql(WORKSPACE_ROWS + " where w.id = ?").param(id).query(PlatformAdmin::workspaceRow).optional()
                .orElseThrow(() -> new NotFoundException("Workspace", id));
        events.publishEvent(AuditEvent.workspace(id, operatorId, "platform.workspace_viewed", "workspace", id, Map.of()));
        long rules = jdbc.sql("select count(*) from automation_rules where workspace_id = ?").param(id).query(Long.class).single();
        long proposals = jdbc.sql("select count(*) from proposals where workspace_id = ?").param(id).query(Long.class).single();
        long tickets = jdbc.sql("select count(*) from support_tickets where workspace_id = ? and status <> 'RESOLVED'")
                .param(id).query(Long.class).single();
        return new WorkspaceDetails(row, workspaces.members(id), features.forWorkspace(id), features.overrides(id), rules, proposals, tickets);
    }

    void suspend(UUID workspaceId, String reason, UUID operatorId) {
        if (reason.isBlank()) throw new BadRequestException("A reason is required");
        workspaces.setSuspended(workspaceId, reason.trim(), operatorId);
    }

    void reactivate(UUID workspaceId, UUID operatorId) {
        workspaces.setSuspended(workspaceId, null, operatorId);
    }

    Page<UserRow> users(@Nullable String query, @Nullable Boolean disabled, int page, int size) {
        String where = " " + """
                 where (cast(? as text) is null or u.email ilike ? or u.full_name ilike ?)
                   and (cast(? as boolean) is null or (u.disabled_at is not null) = ?)""";
        String like = query == null || query.isBlank() ? null : "%" + query.trim().replace("%", "\\%") + "%";
        List<UserRow> rows = jdbc.sql("""
                        select u.id, u.email, u.full_name, u.created_at, u.disabled_at, u.disabled_reason, u.totp_enabled_at is not null as tfa,
                               (select count(*) from workspace_members m where m.user_id = u.id) as workspaces,
                               (select max(a.created_at) from audit_events a where a.actor_id = u.id and a.action = 'auth.login') as last_login
                        from users u""" + where + " order by u.created_at desc limit ? offset ?")
                .param(like).param(like).param(like).param(disabled).param(disabled).param(size).param(page * size)
                .query((rs, n) -> new UserRow(rs.getObject("id", UUID.class), rs.getString("email"), rs.getString("full_name"),
                        rs.getTimestamp("created_at").toInstant(), instant(rs.getTimestamp("disabled_at")), rs.getString("disabled_reason"),
                        rs.getBoolean("tfa"), rs.getLong("workspaces"), instant(rs.getTimestamp("last_login")),
                        operators.isOperator(rs.getString("email"))))
                .list();
        long total = jdbc.sql("select count(*) from users u" + where)
                .param(like).param(like).param(like).param(disabled).param(disabled).query(Long.class).single();
        return new Page<>(rows, total, page, size);
    }

    void disableUser(UUID userId, String reason, UUID operatorId) {
        if (reason.isBlank()) throw new BadRequestException("A reason is required");
        if (userId.equals(operatorId)) throw new BadRequestException("You cannot disable your own account");
        if (operators.isOperator(userId)) throw new BadRequestException("Platform operators cannot be disabled here");
        accounts.setDisabled(userId, reason.trim(), operatorId);
    }

    void enableUser(UUID userId, UUID operatorId) {
        accounts.setDisabled(userId, null, operatorId);
    }

    Health health() {
        long start = System.nanoTime();
        String schema = jdbc.sql("select coalesce((select version from flyway_schema_history where success and version is not null order by installed_rank desc limit 1), '?')").query(String.class).single();
        long latency = Duration.ofNanos(System.nanoTime() - start).toMillis();
        Runtime rt = Runtime.getRuntime();
        return jdbc.sql("""
                        select (select count(*) from event_publication where completion_date is null
                                 and publication_date > now() - interval '1 minute') as pending,
                               (select count(*) from event_publication where completion_date is null
                                 and publication_date <= now() - interval '1 minute') as stuck,
                               (select count(*) from automation_runs where status in ('QUEUED', 'RUNNING', 'RETRYING')) as queue,
                               (select count(*) from automation_runs where status = 'FAILED' and finished_at > now() - interval '1 day') as failed,
                               (select count(*) from spring_session where expiry_time > (extract(epoch from now()) * 1000)) as sessions,
                               (select count(*) from login_throttle where locked_until > now()) as locked,
                               (select count(*) from support_tickets where status <> 'RESOLVED') as tickets""")
                .query((rs, n) -> {
                    long stuck = rs.getLong("stuck");
                    long failed = rs.getLong("failed");
                    String status = stuck > 0 || latency > 500 ? "DEGRADED" : failed > 0 ? "WARNING" : "UP";
                    return new Health(status, latency, schema, Duration.ofMillis(ManagementFactory.getRuntimeMXBean().getUptime()),
                            (rt.totalMemory() - rt.freeMemory()) / (1024 * 1024), rt.maxMemory() / (1024 * 1024),
                            rt.availableProcessors(), rs.getLong("pending"), stuck, rs.getLong("queue"), failed,
                            rs.getLong("sessions"), rs.getLong("locked"), rs.getLong("tickets"), Instant.now());
                })
                .single();
    }

    Page<OperatorAction> operatorLog(int page, int size) {
        return new Page<>(jdbc.sql("""
                                select a.id, u.email, a.action, a.entity_type, a.entity_id, w.name, a.detail::text as detail, a.created_at
                                from audit_events a left join users u on u.id = a.actor_id left join workspaces w on w.id = a.workspace_id
                                where a.action like 'platform.%' order by a.created_at desc limit ? offset ?""")
                .param(size).param(page * size)
                .query((rs, n) -> new OperatorAction(rs.getObject("id", UUID.class), rs.getString("email"), rs.getString("action"),
                        rs.getString("entity_type"), rs.getObject("entity_id", UUID.class), rs.getString("name"),
                        rs.getString("detail"), rs.getTimestamp("created_at").toInstant()))
                .list(),
                jdbc.sql("select count(*) from audit_events where action like 'platform.%'").query(Long.class).single(), page, size);
    }

    private static WorkspaceRow workspaceRow(ResultSet rs, int n) throws SQLException {
        return new WorkspaceRow(rs.getObject("id", UUID.class), rs.getString("name"), rs.getTimestamp("created_at").toInstant(),
                instant(rs.getTimestamp("suspended_at")), rs.getString("suspended_reason"), rs.getString("owner_email"),
                rs.getLong("members"), rs.getLong("leads"), rs.getLong("calls30"), instant(rs.getTimestamp("last_call")));
    }
}
