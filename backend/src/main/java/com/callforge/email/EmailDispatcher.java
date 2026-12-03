package com.callforge.email;

import com.callforge.email.MailProvider.Inbound;
import com.callforge.email.MailProvider.OutgoingMail;
import com.callforge.email.MailProvider.Sent;
import com.callforge.email.MailProvider.Tokens;
import com.callforge.email.MailProvider.Type;
import com.callforge.identity.SecretCipher;
import com.callforge.lead.Leads;
import com.callforge.notification.NotificationType;
import com.callforge.notification.Notifications;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Sends due messages and detects replies. A message is claimed (SCHEDULED → SENDING) before the
 * provider call, so two instances never send it twice; a crash mid-send leaves it SENDING rather
 * than risking a duplicate e-mail, and the run after five minutes marks it FAILED for a person to check.
 */
@Component
class EmailDispatcher {

    private static final Logger log = LoggerFactory.getLogger(EmailDispatcher.class);

    private final JdbcClient jdbc;
    private final Map<Type, MailProvider> providers;
    private final SecretCipher cipher;
    private final Leads leads;
    private final Notifications notifications;
    private final TransactionTemplate tx;

    EmailDispatcher(JdbcClient jdbc, List<MailProvider> providers, SecretCipher cipher, Leads leads,
                    Notifications notifications, TransactionTemplate tx) {
        this.jdbc = jdbc;
        this.providers = providers.stream().collect(Collectors.toMap(MailProvider::type, Function.identity()));
        this.cipher = cipher;
        this.leads = leads;
        this.notifications = notifications;
        this.tx = tx;
    }

    private record Account(UUID id, UUID workspaceId, UUID userId, Type provider, String address, @Nullable String accessToken,
                           @Nullable String refreshToken, @Nullable Instant expiresAt, @Nullable String senderName) {
    }

    private record Claimed(UUID id, UUID workspaceId, UUID leadId, UUID accountId, String to, String subject, String body,
                           boolean stopOnReply, Instant createdAt) {
    }

    @Scheduled(fixedDelayString = "${callforge.email.send-interval:20s}", initialDelayString = "10s")
    void sendDue() {
        jdbc.sql("""
                        update email_messages set status = 'FAILED', error = 'Interrupted while sending; check the mailbox before resending'
                        where status = 'SENDING' and scheduled_at < now() - interval '5 minutes'""").update();
        List<UUID> due = jdbc.sql("select id from email_messages where status = 'SCHEDULED' and scheduled_at <= now() order by scheduled_at limit 50")
                .query(UUID.class).list();
        due.forEach(this::dispatch);
    }

    /** Sends one message if it is still scheduled and due. */
    void dispatch(UUID messageId) {
        Claimed m = tx.execute(s -> jdbc.sql("""
                        update email_messages set status = 'SENDING'
                        where id = (select id from email_messages where id = ? and status = 'SCHEDULED' and scheduled_at <= now()
                                    for update skip locked)
                        returning id, workspace_id, lead_id, account_id, to_address, subject, body, stop_on_reply, created_at""")
                .param(messageId)
                .query((rs, n) -> new Claimed(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getObject(3, UUID.class),
                        rs.getObject(4, UUID.class), rs.getString(5), rs.getString(6), rs.getString(7), rs.getBoolean(8),
                        rs.getTimestamp(9).toInstant()))
                .optional().orElse(null));
        if (m == null) return;
        try {
            if (m.accountId() == null) {
                cancel(m.id(), "DISCONNECTED");
                return;
            }
            if (leads.details(m.workspaceId(), m.leadId()).doNotContact()) {
                cancel(m.id(), "DO_NOT_CONTACT");
                return;
            }
            if (m.stopOnReply() && repliedSince(m.leadId(), m.createdAt())) {
                cancel(m.id(), "REPLIED");
                return;
            }
            Account account = account(m.accountId());
            String token = freshToken(account);
            String thread = jdbc.sql("""
                            select thread_id from email_messages where lead_id = ? and account_id = ? and status = 'SENT'
                              and thread_id is not null order by sent_at desc limit 1""")
                    .param(m.leadId()).param(account.id()).query(String.class).optional().orElse(null);
            Sent sent = provider(account).send(token, new OutgoingMail(account.address(), account.senderName(), m.to(), m.subject(),
                    m.body(), thread));
            jdbc.sql("""
                            update email_messages set status = 'SENT', sent_at = now(), from_address = ?, provider_message_id = ?,
                                   thread_id = ?, error = null where id = ?""")
                    .param(account.address()).param(sent.messageId()).param(sent.threadId()).param(m.id()).update();
        } catch (RuntimeException e) {
            String error = e instanceof MailException ? e.getMessage() : "Sending failed: " + e.getClass().getSimpleName();
            log.info("E-mail {} failed: {}", m.id(), e.getMessage());
            jdbc.sql("update email_messages set status = 'FAILED', error = ? where id = ?").param(error).param(m.id()).update();
        }
    }

    private void cancel(UUID id, String reason) {
        jdbc.sql("update email_messages set status = 'CANCELLED', cancel_reason = ? where id = ?").param(reason).param(id).update();
    }

    private boolean repliedSince(UUID leadId, Instant since) {
        return jdbc.sql("select exists (select 1 from email_messages where lead_id = ? and direction = 'INBOUND' and created_at >= ?)")
                .param(leadId).param(Timestamp.from(since)).query(Boolean.class).single();
    }

    // ------------------------------------------------------------------ replies

    @Scheduled(fixedDelayString = "${callforge.email.sync-interval:5m}", initialDelayString = "30s")
    void syncReplies() {
        List<UUID> accounts = jdbc.sql("select id from email_accounts where status = 'CONNECTED'").query(UUID.class).list();
        for (UUID id : accounts) {
            try {
                syncAccount(id);
            } catch (RuntimeException e) {
                log.info("Reply sync failed for mailbox {}: {}", id, e.getMessage());
                jdbc.sql("update email_accounts set last_error = ? where id = ?")
                        .param(e instanceof MailException ? e.getMessage() : e.getClass().getSimpleName()).param(id).update();
            }
        }
    }

    /** Fetches replies in the threads of the last 30 days and stops pending follow-ups to leads that answered. */
    int syncAccount(UUID accountId) {
        Account account = account(accountId);
        String token = freshToken(account);
        record Thread(String threadId, UUID leadId) {
        }
        List<Thread> threads = jdbc.sql("""
                        select distinct on (thread_id) thread_id, lead_id from email_messages
                        where account_id = ? and direction = 'OUTBOUND' and status = 'SENT' and thread_id is not null
                          and sent_at > now() - interval '30 days'
                        order by thread_id, sent_at desc""")
                .param(accountId).query((rs, n) -> new Thread(rs.getString(1), rs.getObject(2, UUID.class))).list();
        int received = 0;
        for (Thread t : threads) {
            for (Inbound in : provider(account).replies(token, t.threadId(), account.address())) {
                received += tx.execute(s -> recordReply(account, t.leadId(), t.threadId(), in));
            }
        }
        jdbc.sql("update email_accounts set last_synced_at = now(), last_error = null where id = ?").param(accountId).update();
        return received;
    }

    private int recordReply(Account account, UUID leadId, String threadId, Inbound in) {
        int inserted = jdbc.sql("""
                        insert into email_messages (id, workspace_id, lead_id, user_id, account_id, direction, from_address, to_address,
                                                    subject, body, status, sent_at, provider_message_id, thread_id, stop_on_reply, created_at)
                        values (?, ?, ?, ?, ?, 'INBOUND', ?, ?, ?, ?, 'RECEIVED', ?, ?, ?, false, now())
                        on conflict (account_id, provider_message_id) where direction = 'INBOUND' do nothing""")
                .param(UUID.randomUUID()).param(account.workspaceId()).param(leadId).param(account.userId()).param(account.id())
                .param(truncate(in.from(), 320)).param(account.address()).param(truncate(in.subject().isBlank() ? "(no subject)" : in.subject(), 300))
                .param(in.body()).param(Timestamp.from(in.receivedAt())).param(in.messageId()).param(threadId).update();
        if (inserted == 0) return 0;
        int stopped = jdbc.sql("""
                        update email_messages set status = 'CANCELLED', cancel_reason = 'REPLIED'
                        where lead_id = ? and status = 'SCHEDULED' and stop_on_reply""").param(leadId).update();
        String company = leads.companyNames(account.workspaceId(), List.of(leadId)).getOrDefault(leadId, "");
        notifications.notify(account.workspaceId(), account.userId(), NotificationType.EMAIL_REPLY,
                Map.of("company", company, "from", in.from(), "stopped", stopped), "/leads/" + leadId, "lead", leadId,
                "email-reply:" + in.messageId());
        return 1;
    }

    // ------------------------------------------------------------------ helpers

    private Account account(UUID id) {
        return jdbc.sql("""
                        select a.*, u.full_name from email_accounts a join users u on u.id = a.user_id where a.id = ?""")
                .param(id)
                .query((rs, n) -> new Account(rs.getObject("id", UUID.class), rs.getObject("workspace_id", UUID.class),
                        rs.getObject("user_id", UUID.class), Type.valueOf(rs.getString("provider")), rs.getString("address"),
                        rs.getString("access_token"), rs.getString("refresh_token"), EmailService.instant(rs.getTimestamp("token_expires_at")),
                        rs.getString("full_name")))
                .single();
    }

    /** Decrypts the access token, refreshing it first when it expires within a minute. */
    private String freshToken(Account account) {
        if (account.accessToken() == null) throw new MailException("The mailbox is not connected");
        if (account.expiresAt() != null && account.expiresAt().isAfter(Instant.now().plusSeconds(60))) {
            return cipher.decrypt(account.accessToken());
        }
        if (account.refreshToken() == null) throw new MailException("The mailbox connection expired; connect it again");
        try {
            Tokens t = provider(account).refresh(cipher.decrypt(account.refreshToken()));
            jdbc.sql("update email_accounts set access_token = ?, refresh_token = ?, token_expires_at = ? where id = ?")
                    .param(cipher.encrypt(t.accessToken())).param(t.refreshToken() == null ? account.refreshToken() : cipher.encrypt(t.refreshToken()))
                    .param(Timestamp.from(t.expiresAt())).param(account.id()).update();
            return t.accessToken();
        } catch (MailException e) {
            jdbc.sql("update email_accounts set status = 'ERROR', last_error = ? where id = ?")
                    .param("The mailbox connection expired; connect it again").param(account.id()).update();
            throw e;
        }
    }

    private MailProvider provider(Account account) {
        MailProvider p = providers.get(account.provider());
        if (p == null || !p.configured()) throw new MailException(account.provider() + " is no longer configured on this server");
        return p;
    }

    private static String truncate(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max);
    }
}
