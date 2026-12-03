package com.callforge.platform;

import com.callforge.shared.AuditEvent;
import com.callforge.shared.BadRequestException;
import com.callforge.shared.Ids;
import com.callforge.shared.NotFoundException;
import com.callforge.shared.Page;
import com.callforge.workspace.Workspaces;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.Nullable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/** Problem reports, questions, feedback and abuse reports from users, triaged by operators. */
@Service
public class SupportTickets {

    public enum Category { BUG, QUESTION, FEEDBACK, ABUSE }

    public enum TicketStatus { OPEN, IN_PROGRESS, RESOLVED }

    public record NewTicket(@NotNull Category category, @NotBlank @Size(max = 200) String subject,
                            @NotBlank @Size(max = 5000) String body, @Nullable UUID workspaceId,
                            @Nullable @Size(max = 500) String pageUrl) {
    }

    public record TicketView(UUID id, Category category, String subject, String body, TicketStatus status,
                             @Nullable String operatorNote, @Nullable UUID workspaceId, @Nullable String workspaceName,
                             @Nullable String reporterEmail, @Nullable String pageUrl, Instant createdAt,
                             Instant updatedAt, @Nullable Instant resolvedAt) {
    }

    private final JdbcClient jdbc;
    private final Workspaces workspaces;
    private final ApplicationEventPublisher events;

    SupportTickets(JdbcClient jdbc, Workspaces workspaces, ApplicationEventPublisher events) {
        this.jdbc = jdbc;
        this.workspaces = workspaces;
        this.events = events;
    }

    private static final String SELECT = """
            select t.*, w.name as workspace_name, u.email as reporter_email from support_tickets t
            left join workspaces w on w.id = t.workspace_id left join users u on u.id = t.user_id""";

    @Transactional
    public TicketView submit(UUID userId, NewTicket ticket) {
        if (ticket.workspaceId() != null && !workspaces.isMember(ticket.workspaceId(), userId)) {
            throw new BadRequestException("Not a member of this workspace");
        }
        long recent = jdbc.sql("select count(*) from support_tickets where user_id = ? and created_at > now() - interval '1 hour'")
                .param(userId).query(Long.class).single();
        if (recent >= 10) throw new BadRequestException("Too many reports in the last hour. Please try again later.");
        UUID id = Ids.newId();
        jdbc.sql("""
                        insert into support_tickets (id, workspace_id, user_id, category, subject, body, page_url, status, created_at, updated_at)
                        values (?, ?, ?, ?, ?, ?, ?, 'OPEN', now(), now())""")
                .param(id).param(ticket.workspaceId()).param(userId).param(ticket.category().name())
                .param(ticket.subject().trim()).param(ticket.body().trim()).param(ticket.pageUrl()).update();
        events.publishEvent(AuditEvent.account(userId, "support.ticket_submitted", Map.of("ticket", id, "category", ticket.category())));
        return get(id);
    }

    public Page<TicketView> mine(UUID userId, int page, int size) {
        return new Page<>(jdbc.sql(SELECT + " where t.user_id = ? order by t.created_at desc limit ? offset ?")
                .param(userId).param(size).param(page * size).query(SupportTickets::ticket).list(),
                jdbc.sql("select count(*) from support_tickets where user_id = ?").param(userId).query(Long.class).single(), page, size);
    }

    Page<TicketView> all(@Nullable TicketStatus status, @Nullable Category category, int page, int size) {
        String where = " where (cast(? as text) is null or t.status = ?) and (cast(? as text) is null or t.category = ?)";
        String s = status == null ? null : status.name();
        String c = category == null ? null : category.name();
        return new Page<>(jdbc.sql(SELECT + where + " order by (t.status = 'RESOLVED'), t.created_at desc limit ? offset ?")
                .param(s).param(s).param(c).param(c).param(size).param(page * size).query(SupportTickets::ticket).list(),
                jdbc.sql("select count(*) from support_tickets t" + where).param(s).param(s).param(c).param(c)
                        .query(Long.class).single(), page, size);
    }

    @Transactional
    TicketView update(UUID id, TicketStatus status, @Nullable String note, UUID operatorId) {
        int n = jdbc.sql("""
                        update support_tickets set status = ?, operator_note = ?, updated_at = now(),
                               resolved_at = case when ? = 'RESOLVED' then coalesce(resolved_at, now()) else null end
                        where id = ?""")
                .param(status.name()).param(note).param(status.name()).param(id).update();
        if (n == 0) throw new NotFoundException("Ticket", id);
        events.publishEvent(new AuditEvent(null, operatorId, "platform.ticket_updated", "support_ticket", id, Map.of("status", status)));
        return get(id);
    }

    private TicketView get(UUID id) {
        return jdbc.sql(SELECT + " where t.id = ?").param(id).query(SupportTickets::ticket).single();
    }

    private static TicketView ticket(ResultSet rs, int n) throws SQLException {
        return new TicketView(rs.getObject("id", UUID.class), Category.valueOf(rs.getString("category")), rs.getString("subject"),
                rs.getString("body"), TicketStatus.valueOf(rs.getString("status")), rs.getString("operator_note"),
                rs.getObject("workspace_id", UUID.class), rs.getString("workspace_name"), rs.getString("reporter_email"),
                rs.getString("page_url"), rs.getTimestamp("created_at").toInstant(), rs.getTimestamp("updated_at").toInstant(),
                instant(rs.getTimestamp("resolved_at")));
    }

    static @Nullable Instant instant(@Nullable Timestamp ts) {
        return ts == null ? null : ts.toInstant();
    }
}
