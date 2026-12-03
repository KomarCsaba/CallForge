package com.callforge.notification;

import com.callforge.followup.TaskType;
import com.callforge.followup.Tasks;
import com.callforge.lead.LeadCommands.BulkAction;
import com.callforge.lead.LeadCommands.BulkUpdate;
import com.callforge.lead.Leads;
import com.callforge.support.Fixtures;
import com.callforge.support.IntegrationTest;
import com.callforge.workspace.WorkspaceAccess;
import com.callforge.workspace.WorkspaceRole;
import org.junit.jupiter.api.Test;
import org.postgresql.PGConnection;
import org.postgresql.PGNotification;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Connection;
import java.sql.DriverManager;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

class NotificationIntegrationTest extends IntegrationTest {

    @Autowired Fixtures fixtures;
    @Autowired Notifications notifications;
    @Autowired Tasks tasks;
    @Autowired Leads leads;
    @Autowired JdbcClient jdbc;
    @Autowired TransactionTemplate tx;
    @Value("${spring.datasource.url}") String url;
    @Value("${spring.datasource.username}") String user;
    @Value("${spring.datasource.password}") String password;

    private List<NotificationView> awaitNotifications(UUID userId, int count) {
        await().atMost(Duration.ofSeconds(10)).until(() -> notifications.list(userId, false, 0, 50).total() >= count);
        return notifications.list(userId, false, 0, 50).items();
    }

    @Test
    void assigningATaskToSomeoneElseNotifiesThem() {
        WorkspaceAccess owner = fixtures.newWorkspace();
        WorkspaceAccess rep = fixtures.addMember(owner, WorkspaceRole.SALES_REP);
        UUID lead = fixtures.lead(owner, "Task Kft.", "+36301230001");
        tasks.create(owner, lead, TaskType.CALLBACK, "Call back about pricing", Instant.now().plus(Duration.ofDays(1)), rep.userId());
        tasks.create(owner, lead, TaskType.TODO, "My own task", Instant.now().plus(Duration.ofDays(1)), null);

        List<NotificationView> got = awaitNotifications(rep.userId(), 2); // MEMBER_ADDED + TASK_ASSIGNED
        assertThat(got).extracting(NotificationView::type)
                .containsExactlyInAnyOrder(NotificationType.TASK_ASSIGNED, NotificationType.MEMBER_ADDED);
        NotificationView task = got.stream().filter(n -> n.type() == NotificationType.TASK_ASSIGNED).findFirst().orElseThrow();
        assertThat(task.params()).containsEntry("title", "Call back about pricing").containsEntry("by", "Owner");
        assertThat(task.link()).isEqualTo("/leads/" + lead);
        // Your own actions do not notify you.
        assertThat(notifications.list(owner.userId(), false, 0, 10).total()).isZero();

        assertThat(notifications.unreadCount(rep.userId())).isEqualTo(2);
        notifications.markRead(owner.userId(), task.id()); // someone else's notification: no effect
        assertThat(notifications.unreadCount(rep.userId())).isEqualTo(2);
        notifications.markRead(rep.userId(), task.id());
        assertThat(notifications.unreadCount(rep.userId())).isEqualTo(1);
        assertThat(notifications.markAllRead(rep.userId())).isEqualTo(1);
        assertThat(notifications.list(rep.userId(), true, 0, 10).items()).isEmpty();
    }

    @Test
    void bulkAssigningLeadsSendsOneNotification() {
        WorkspaceAccess owner = fixtures.newWorkspace();
        WorkspaceAccess rep = fixtures.addMember(owner, WorkspaceRole.SALES_REP);
        List<UUID> ids = List.of(fixtures.lead(owner, "A Kft.", "+36301230002"), fixtures.lead(owner, "B Kft.", "+36301230003"));
        leads.bulkUpdate(owner, new BulkUpdate(ids, BulkAction.ASSIGN, rep.userId(), null, null));

        await().atMost(Duration.ofSeconds(10)).until(() -> notifications.list(rep.userId(), false, 0, 10).items().stream()
                .anyMatch(n -> n.type() == NotificationType.LEADS_ASSIGNED));
        NotificationView n = notifications.list(rep.userId(), false, 0, 10).items().stream()
                .filter(x -> x.type() == NotificationType.LEADS_ASSIGNED).findFirst().orElseThrow();
        assertThat(n.params()).containsEntry("count", 2);
    }

    @Test
    void dueTasksAreRemindedExactlyOnce(@Autowired TaskRemindersAccess reminders) {
        WorkspaceAccess owner = fixtures.newWorkspace();
        UUID lead = fixtures.lead(owner, "Due Kft.", "+36301230004");
        tasks.create(owner, lead, TaskType.CALLBACK, "Due soon", Instant.now().plus(Duration.ofMinutes(5)), null);
        tasks.create(owner, lead, TaskType.CALLBACK, "Next week", Instant.now().plus(Duration.ofDays(7)), null);

        reminders.run();
        reminders.run();
        await().atMost(Duration.ofSeconds(10)).until(() -> notifications.list(owner.userId(), false, 0, 10).total() >= 1);
        await().during(Duration.ofMillis(500)).atMost(Duration.ofSeconds(3))
                .until(() -> notifications.list(owner.userId(), false, 0, 10).total() == 1);
        assertThat(notifications.list(owner.userId(), false, 0, 10).items().getFirst())
                .satisfies(n -> {
                    assertThat(n.type()).isEqualTo(NotificationType.TASK_DUE);
                    assertThat(n.params()).containsEntry("title", "Due soon");
                });
    }

    @Test
    void liveEventsAreSentOnlyWhenTheTransactionCommits() throws Exception {
        WorkspaceAccess owner = fixtures.newWorkspace();
        try (Connection listener = DriverManager.getConnection(url, user, password)) {
            listener.createStatement().execute("LISTEN " + NotificationHub.CHANNEL);
            PGConnection pg = listener.unwrap(PGConnection.class);

            try {
                tx.executeWithoutResult(s -> {
                    notifications.notify(owner.workspaceId(), owner.userId(), NotificationType.TASK_DUE, Map.of("title", "rolled back"),
                            null, null, null, null);
                    throw new IllegalStateException("rollback");
                });
            } catch (IllegalStateException expected) {
                // rolled back
            }
            notifications.notify(owner.workspaceId(), owner.userId(), NotificationType.TASK_DUE, Map.of("title", "kept"),
                    "/tasks", null, null, "test:" + UUID.randomUUID());

            PGNotification[] got = pg.getNotifications(5_000);
            assertThat(got).isNotNull().hasSize(1);
            assertThat(got[0].getParameter()).contains("\"kind\":\"notification\"").contains("kept").contains(owner.userId().toString());
        }
    }

    /** Test access to the package-private reminder job. */
    @org.springframework.boot.test.context.TestConfiguration
    static class Config {
        @org.springframework.context.annotation.Bean
        TaskRemindersAccess taskRemindersAccess(org.springframework.context.ApplicationContext ctx) {
            return () -> {
                Object bean = ctx.getBean("taskReminders");
                try {
                    var m = bean.getClass().getMethod("remind");
                    m.invoke(bean);
                } catch (ReflectiveOperationException e) {
                    throw new IllegalStateException(e);
                }
            };
        }
    }

    interface TaskRemindersAccess {
        void run();
    }
}
