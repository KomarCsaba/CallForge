package com.callforge.followup;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/**
 * Once a minute, marks open tasks that fall due within the lead time and publishes {@link TaskDue}
 * for each. {@code SKIP LOCKED} plus the {@code reminded_at} marker make this safe to run on
 * every instance: each task is reminded exactly once.
 */
@Component
class TaskReminders {

    private final JdbcClient jdbc;
    private final ApplicationEventPublisher events;
    private final Duration leadTime;

    TaskReminders(JdbcClient jdbc, ApplicationEventPublisher events,
                  @Value("${callforge.tasks.reminder-lead-time:10m}") Duration leadTime) {
        this.jdbc = jdbc;
        this.events = events;
        this.leadTime = leadTime;
    }

    @Scheduled(fixedDelayString = "${callforge.tasks.reminder-interval:60s}", initialDelayString = "20s")
    @Transactional
    public int remind() {
        Instant now = Instant.now();
        var due = jdbc.sql("""
                        update tasks set reminded_at = ?
                        where id in (select id from tasks
                                     where completed_at is null and reminded_at is null and due_at <= ? and due_at > ?
                                     order by due_at limit 500 for update skip locked)
                        returning workspace_id, id, assigned_to, title, due_at, lead_id""")
                .param(Timestamp.from(now)).param(Timestamp.from(now.plus(leadTime)))
                // Tasks that were already overdue a day ago are not news any more.
                .param(Timestamp.from(now.minus(Duration.ofDays(1))))
                .query((rs, n) -> new TaskDue(rs.getObject("workspace_id", UUID.class), rs.getObject("id", UUID.class),
                        rs.getObject("assigned_to", UUID.class), rs.getString("title"),
                        rs.getTimestamp("due_at").toInstant(), rs.getObject("lead_id", UUID.class)))
                .list();
        due.forEach(events::publishEvent);
        return due.size();
    }
}
