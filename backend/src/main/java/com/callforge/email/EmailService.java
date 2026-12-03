package com.callforge.email;

import com.callforge.email.EmailModel.AccountView;
import com.callforge.email.EmailModel.Compose;
import com.callforge.email.EmailModel.ConnectResponse;
import com.callforge.email.EmailModel.Direction;
import com.callforge.email.EmailModel.EmailStatus;
import com.callforge.email.EmailModel.MessageStatus;
import com.callforge.email.EmailModel.MessageView;
import com.callforge.email.EmailModel.SaveTemplate;
import com.callforge.email.EmailModel.TemplateView;
import com.callforge.email.MailProvider.Tokens;
import com.callforge.email.MailProvider.Type;
import com.callforge.identity.SecretCipher;
import com.callforge.identity.UserAccounts;
import com.callforge.identity.UserSummary;
import com.callforge.lead.LeadViews.ContactView;
import com.callforge.lead.LeadViews.LeadDetails;
import com.callforge.lead.Leads;
import com.callforge.platform.Feature;
import com.callforge.platform.FeatureFlags;
import com.callforge.shared.AuditEvent;
import com.callforge.shared.BadRequestException;
import com.callforge.shared.ConflictException;
import com.callforge.shared.Ids;
import com.callforge.shared.NotFoundException;
import com.callforge.workspace.Permission;
import com.callforge.workspace.WorkspaceAccess;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Public API of the e-mail module: mailbox connection, templates, composing and history. */
@Service
public class EmailService {

    private final JdbcClient jdbc;
    private final Map<Type, MailProvider> providers;
    private final SecretCipher cipher;
    private final Leads leads;
    private final UserAccounts users;
    private final FeatureFlags features;
    private final ApplicationEventPublisher events;
    private final EmailDispatcher dispatcher;
    private final String redirectUri;

    EmailService(JdbcClient jdbc, List<MailProvider> providers, SecretCipher cipher, Leads leads, UserAccounts users,
                 FeatureFlags features, ApplicationEventPublisher events, EmailDispatcher dispatcher,
                 @Value("${callforge.public-base-url}") String publicBaseUrl) {
        this.jdbc = jdbc;
        this.providers = providers.stream().collect(Collectors.toMap(MailProvider::type, Function.identity()));
        this.cipher = cipher;
        this.leads = leads;
        this.users = users;
        this.features = features;
        this.events = events;
        this.dispatcher = dispatcher;
        this.redirectUri = publicBaseUrl.replaceAll("/$", "") + "/api/v1/email/oauth/callback";
    }

    // ------------------------------------------------------------------ mailbox

    public EmailStatus status(WorkspaceAccess access) {
        Map<Type, Boolean> configured = new EnumMap<>(Type.class);
        providers.values().forEach(p -> configured.put(p.type(), p.configured()));
        AccountView account = jdbc.sql("""
                        select provider, address, status, last_error, last_synced_at from email_accounts
                        where workspace_id = ? and user_id = ?""")
                .param(access.workspaceId()).param(access.userId())
                .query((rs, n) -> new AccountView(Type.valueOf(rs.getString(1)), rs.getString(2), rs.getString(3),
                        rs.getString(4), instant(rs.getTimestamp(5))))
                .optional().orElse(null);
        return new EmailStatus(configured, account);
    }

    /** First half of the OAuth flow; the state ties the callback to this user and workspace. */
    public ConnectResponse connect(WorkspaceAccess access, Type type, String state) {
        access.require(Permission.MANAGE_OWN_LEADS);
        features.require(access.workspaceId(), Feature.EMAIL);
        return new ConnectResponse(provider(type).authorizationUrl(state, redirectUri));
    }

    /** Second half of the OAuth flow: exchanges the code and stores the (encrypted) tokens. */
    @Transactional
    public void completeConnection(UUID workspaceId, UUID userId, Type type, String code) {
        MailProvider provider = provider(type);
        Tokens tokens = provider.exchange(code, redirectUri);
        String address = provider.address(tokens.accessToken());
        if (address.isBlank()) address = users.findById(userId).map(UserSummary::email).orElseThrow();
        jdbc.sql("""
                        insert into email_accounts (id, workspace_id, user_id, provider, address, access_token, refresh_token,
                                                    token_expires_at, status, created_at)
                        values (?, ?, ?, ?, ?, ?, ?, ?, 'CONNECTED', now())
                        on conflict (workspace_id, user_id) do update set provider = excluded.provider, address = excluded.address,
                            access_token = excluded.access_token, refresh_token = excluded.refresh_token,
                            token_expires_at = excluded.token_expires_at, status = 'CONNECTED', last_error = null""")
                .param(Ids.newId()).param(workspaceId).param(userId).param(type.name()).param(address)
                .param(cipher.encrypt(tokens.accessToken()))
                .param(tokens.refreshToken() == null ? null : cipher.encrypt(tokens.refreshToken()))
                .param(Timestamp.from(tokens.expiresAt())).update();
        events.publishEvent(AuditEvent.workspace(workspaceId, userId, "email.connected", "user", userId,
                Map.of("provider", type.name(), "address", address)));
    }

    @Transactional
    public void disconnect(WorkspaceAccess access) {
        jdbc.sql("""
                        update email_messages set status = 'CANCELLED', cancel_reason = 'DISCONNECTED'
                        where workspace_id = ? and user_id = ? and status = 'SCHEDULED'""")
                .param(access.workspaceId()).param(access.userId()).update();
        int n = jdbc.sql("delete from email_accounts where workspace_id = ? and user_id = ?")
                .param(access.workspaceId()).param(access.userId()).update();
        if (n > 0) {
            events.publishEvent(AuditEvent.workspace(access.workspaceId(), access.userId(), "email.disconnected", "user",
                    access.userId(), Map.of()));
        }
    }

    // ------------------------------------------------------------------ templates

    public List<TemplateView> templates(WorkspaceAccess access) {
        access.require(Permission.VIEW_DATA);
        return jdbc.sql("select * from email_templates where workspace_id = ? order by name").param(access.workspaceId())
                .query(EmailService::template).list();
    }

    @Transactional
    public TemplateView saveTemplate(WorkspaceAccess access, @Nullable UUID id, SaveTemplate cmd) {
        access.require(Permission.MANAGE_CAMPAIGNS);
        UUID templateId = id == null ? Ids.newId() : id;
        if (id == null) {
            jdbc.sql("""
                            insert into email_templates (id, workspace_id, name, subject, body, created_by, created_at, updated_at)
                            values (?, ?, ?, ?, ?, ?, now(), now())""")
                    .param(templateId).param(access.workspaceId()).param(cmd.name().trim()).param(cmd.subject()).param(cmd.body())
                    .param(access.userId()).update();
        } else if (jdbc.sql("update email_templates set name = ?, subject = ?, body = ?, updated_at = now() where id = ? and workspace_id = ?")
                .param(cmd.name().trim()).param(cmd.subject()).param(cmd.body()).param(id).param(access.workspaceId()).update() == 0) {
            throw new NotFoundException("Template", id);
        }
        return jdbc.sql("select * from email_templates where id = ?").param(templateId).query(EmailService::template).single();
    }

    @Transactional
    public void deleteTemplate(WorkspaceAccess access, UUID id) {
        access.require(Permission.MANAGE_CAMPAIGNS);
        jdbc.sql("delete from email_templates where id = ? and workspace_id = ?").param(id).param(access.workspaceId()).update();
    }

    // ------------------------------------------------------------------ messages

    public List<MessageView> forLead(WorkspaceAccess access, UUID leadId) {
        access.require(Permission.VIEW_DATA);
        if (!leads.exists(access.workspaceId(), leadId)) throw new NotFoundException("Lead", leadId);
        return jdbc.sql("""
                        select m.*, u.full_name as sender_name from email_messages m left join users u on u.id = m.user_id
                        where m.workspace_id = ? and m.lead_id = ? order by coalesce(m.sent_at, m.scheduled_at, m.created_at) desc""")
                .param(access.workspaceId()).param(leadId).query(EmailService::message).list();
    }

    /** Writes a message to a lead; sends it now, or schedules it for {@code sendAt}. */
    public MessageView compose(WorkspaceAccess access, UUID leadId, Compose cmd) {
        access.require(Permission.MANAGE_OWN_LEADS);
        features.require(access.workspaceId(), Feature.EMAIL);
        LeadDetails lead = leads.details(access.workspaceId(), leadId);
        if (lead.doNotContact()) throw new ConflictException("This lead must not be contacted");
        UUID accountId = jdbc.sql("select id from email_accounts where workspace_id = ? and user_id = ? and status = 'CONNECTED'")
                .param(access.workspaceId()).param(access.userId()).query(UUID.class).optional()
                .orElseThrow(() -> new BadRequestException("Connect your mailbox first (Settings → E-mail)"));
        ContactView contact = primaryContact(lead);
        String to = cmd.to() != null && !cmd.to().isBlank() ? cmd.to().trim()
                : Optional.ofNullable(contact).map(ContactView::email).orElse(null);
        if (to == null || to.isBlank()) throw new BadRequestException("The lead has no e-mail address; enter one");
        UserSummary sender = users.findById(access.userId()).orElseThrow();
        Map<String, String> vars = Map.of(
                "firstName", contact == null ? "" : givenName(contact.fullName(), access.defaultRegion()),
                "contactName", contact == null ? "" : contact.fullName(),
                "company", lead.company().name(),
                "senderName", sender.fullName());
        Instant sendAt = cmd.sendAt();
        if (sendAt != null && sendAt.isAfter(Instant.now().plus(Duration.ofDays(365)))) {
            throw new BadRequestException("Messages can be scheduled at most a year ahead");
        }
        boolean now = sendAt == null || !sendAt.isAfter(Instant.now().plusSeconds(30));
        UUID id = Ids.newId();
        jdbc.sql("""
                        insert into email_messages (id, workspace_id, lead_id, user_id, account_id, direction, to_address, subject, body,
                                                    status, scheduled_at, stop_on_reply, created_at)
                        values (?, ?, ?, ?, ?, 'OUTBOUND', ?, ?, ?, 'SCHEDULED', ?, ?, now())""")
                .param(id).param(access.workspaceId()).param(leadId).param(access.userId()).param(accountId).param(to)
                .param(render(cmd.subject(), vars)).param(render(cmd.body(), vars))
                .param(Timestamp.from(now ? Instant.now() : sendAt)).param(cmd.stopOnReply() == null || cmd.stopOnReply())
                .update();
        events.publishEvent(AuditEvent.workspace(access.workspaceId(), access.userId(), now ? "email.sent" : "email.scheduled",
                "lead", leadId, Map.of("to", to)));
        if (now) dispatcher.dispatch(id);
        return get(access.workspaceId(), id);
    }

    @Transactional
    public void cancel(WorkspaceAccess access, UUID messageId) {
        access.require(Permission.MANAGE_OWN_LEADS);
        int n = jdbc.sql("""
                        update email_messages set status = 'CANCELLED', cancel_reason = 'BY_USER'
                        where id = ? and workspace_id = ? and status = 'SCHEDULED'
                          and (user_id = ? or ?)""")
                .param(messageId).param(access.workspaceId()).param(access.userId()).param(access.can(Permission.MANAGE_ALL_LEADS))
                .update();
        if (n == 0) throw new ConflictException("Only your scheduled messages can be cancelled");
    }

    MessageView get(UUID workspaceId, UUID id) {
        return jdbc.sql("""
                        select m.*, u.full_name as sender_name from email_messages m left join users u on u.id = m.user_id
                        where m.workspace_id = ? and m.id = ?""")
                .param(workspaceId).param(id).query(EmailService::message).optional()
                .orElseThrow(() -> new NotFoundException("Message", id));
    }

    private MailProvider provider(Type type) {
        MailProvider p = providers.get(type);
        if (p == null || !p.configured()) throw new BadRequestException(type + " is not configured on this server");
        return p;
    }

    private static @Nullable ContactView primaryContact(LeadDetails lead) {
        return lead.contacts().stream().filter(c -> c.id().equals(lead.primaryContactId())).findFirst()
                .or(() -> lead.contacts().stream().filter(c -> c.email() != null).findFirst())
                .or(() -> lead.contacts().stream().findFirst()).orElse(null);
    }

    /** Hungarian names put the family name first ("Kovács Anna"), so there the given name is the last word. */
    static String givenName(String fullName, String region) {
        String[] parts = fullName.trim().split("\\s+");
        if (parts.length < 2) return parts[0];
        return "HU".equalsIgnoreCase(region) ? parts[parts.length - 1] : parts[0];
    }

    static String render(String text, Map<String, String> vars) {
        String out = text;
        for (Map.Entry<String, String> v : vars.entrySet()) {
            out = out.replaceAll("\\{\\{\\s*" + v.getKey() + "\\s*}}", java.util.regex.Matcher.quoteReplacement(v.getValue()));
        }
        return out;
    }

    private static TemplateView template(ResultSet rs, int n) throws SQLException {
        return new TemplateView(rs.getObject("id", UUID.class), rs.getString("name"), rs.getString("subject"), rs.getString("body"),
                rs.getTimestamp("updated_at").toInstant());
    }

    static MessageView message(ResultSet rs, int n) throws SQLException {
        return new MessageView(rs.getObject("id", UUID.class), rs.getObject("lead_id", UUID.class),
                Direction.valueOf(rs.getString("direction")), rs.getString("from_address"), rs.getString("to_address"),
                rs.getString("subject"), rs.getString("body"), MessageStatus.valueOf(rs.getString("status")),
                instant(rs.getTimestamp("scheduled_at")), instant(rs.getTimestamp("sent_at")), rs.getBoolean("stop_on_reply"),
                rs.getString("error"), rs.getString("cancel_reason"), rs.getString("sender_name"),
                rs.getTimestamp("created_at").toInstant());
    }

    static @Nullable Instant instant(@Nullable Timestamp ts) {
        return ts == null ? null : ts.toInstant();
    }
}
