package com.callforge.email;

import com.callforge.email.EmailModel.Compose;
import com.callforge.email.EmailModel.MessageStatus;
import com.callforge.email.EmailModel.MessageView;
import com.callforge.email.EmailModel.SaveTemplate;
import com.callforge.email.MailProvider.Type;
import com.callforge.lead.LeadCommands.CreateLead;
import com.callforge.lead.LeadCommands.UpdateLead;
import com.callforge.lead.LeadViews.LeadDetails;
import com.callforge.lead.Leads;
import com.callforge.notification.NotificationType;
import com.callforge.notification.Notifications;
import com.callforge.shared.BadRequestException;
import com.callforge.shared.ConflictException;
import com.callforge.support.Fixtures;
import com.callforge.support.IntegrationTest;
import com.callforge.workspace.WorkspaceAccess;
import jakarta.servlet.http.Cookie;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@AutoConfigureMockMvc
class EmailIntegrationTest extends IntegrationTest {

    @Autowired Fixtures fixtures;
    @Autowired EmailService email;
    @Autowired EmailDispatcher dispatcher;
    @Autowired DevOutboxProvider devOutbox;
    @Autowired Leads leads;
    @Autowired Notifications notifications;
    @Autowired JdbcClient jdbc;
    @Autowired MockMvc mvc;

    private UUID lead(WorkspaceAccess access, String contact, String address) {
        return leads.create(access, new CreateLead("Mail Kft.", null, null, null, "Budapest", null, null, contact, null, address,
                Fixtures.nextPhone(), "test", null, BigDecimal.ONE, null, null)).id();
    }

    private WorkspaceAccess connected() {
        WorkspaceAccess access = fixtures.newWorkspace();
        email.completeConnection(access.workspaceId(), access.userId(), Type.DEV, "dev");
        return access;
    }

    @Test
    void sendsNowWithVariablesAndKeepsHistory() {
        WorkspaceAccess access = connected();
        UUID lead = lead(access, "Kovács Anna", "anna@mail.test");
        MessageView sent = email.compose(access, lead, new Compose(null, "Ajánlat – {{company}}",
                "Kedves {{firstName}}!\n\nÜdvözlettel: {{senderName}}", null, null));
        assertThat(sent.status()).isEqualTo(MessageStatus.SENT);
        assertThat(sent.toAddress()).isEqualTo("anna@mail.test");
        assertThat(sent.subject()).isEqualTo("Ajánlat – Mail Kft.");
        assertThat(sent.body()).startsWith("Kedves Anna!").endsWith("Üdvözlettel: Owner");
        assertThat(email.forLead(access, lead)).hasSize(1);
        assertThat(email.status(access).account()).isNotNull();
    }

    @Test
    void aReplyStopsScheduledFollowUpsAndNotifies() {
        WorkspaceAccess access = connected();
        UUID lead = lead(access, "Nagy Péter", "peter@mail.test");
        MessageView first = email.compose(access, lead, new Compose(null, "Hello", "First", null, null));
        MessageView followUp = email.compose(access, lead, new Compose(null, "Follow-up", "Second",
                Instant.now().plus(Duration.ofDays(3)), true));
        assertThat(followUp.status()).isEqualTo(MessageStatus.SCHEDULED);

        String thread = jdbc.sql("select thread_id from email_messages where id = ?").param(first.id()).query(String.class).single();
        devOutbox.simulateReply(thread, "peter@mail.test", "Thanks, call me tomorrow");
        UUID account = jdbc.sql("select id from email_accounts where workspace_id = ?").param(access.workspaceId()).query(UUID.class).single();
        assertThat(dispatcher.syncAccount(account)).isEqualTo(1);
        assertThat(dispatcher.syncAccount(account)).isZero(); // already recorded

        List<MessageView> history = email.forLead(access, lead);
        assertThat(history).extracting(MessageView::status)
                .containsExactlyInAnyOrder(MessageStatus.SENT, MessageStatus.CANCELLED, MessageStatus.RECEIVED);
        assertThat(email.get(access.workspaceId(), followUp.id()).cancelReason()).isEqualTo("REPLIED");
        await().atMost(Duration.ofSeconds(10)).until(() -> notifications.list(access.userId(), false, 0, 10).items().stream()
                .anyMatch(n -> n.type() == NotificationType.EMAIL_REPLY));
    }

    @Test
    void doNotContactAndFailuresAreHandled() {
        WorkspaceAccess access = connected();
        UUID lead = lead(access, "Szabó Éva", "eva@mail.test");
        MessageView scheduled = email.compose(access, lead, new Compose(null, "Later", "Body", Instant.now().plusSeconds(120), true));
        MessageView failed = email.compose(access, lead, new Compose("nobody@mail.invalid", "Bad", "Body", null, null));
        assertThat(failed.status()).isEqualTo(MessageStatus.FAILED);
        assertThat(failed.error()).contains("Recipient rejected");

        LeadDetails d = leads.details(access.workspaceId(), lead);
        leads.update(access, lead, new UpdateLead(d.company().name(), null, null, null, null, null, null, d.status(), d.priority(),
                d.estimatedValue(), d.source(), d.ownerId(), true, d.notes(), null));
        assertThatThrownBy(() -> email.compose(access, lead, new Compose(null, "x", "y", null, null)))
                .isInstanceOf(ConflictException.class);
        jdbc.sql("update email_messages set scheduled_at = now() where id = ?").param(scheduled.id()).update();
        dispatcher.dispatch(scheduled.id());
        assertThat(email.get(access.workspaceId(), scheduled.id()).cancelReason()).isEqualTo("DO_NOT_CONTACT");
    }

    @Test
    void composingNeedsAConnectedMailboxAndTemplatesAreManaged() {
        WorkspaceAccess access = fixtures.newWorkspace();
        UUID lead = lead(access, "Tóth Gábor", "gabor@mail.test");
        assertThatThrownBy(() -> email.compose(access, lead, new Compose(null, "x", "y", null, null)))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("Connect your mailbox");
        var template = email.saveTemplate(access, null, new SaveTemplate("Intro", "Hello {{company}}", "Hi {{firstName}}"));
        assertThat(email.templates(access)).extracting(t -> t.name()).containsExactly("Intro");
        email.deleteTemplate(access, template.id());
        assertThat(email.templates(access)).isEmpty();
        assertThat(EmailService.givenName("Kovács Anna", "HU")).isEqualTo("Anna");
        assertThat(EmailService.givenName("Anna Smith", "GB")).isEqualTo("Anna");
    }

    @Test
    void oauthCallbackChecksTheState() throws Exception {
        Cookie cookie = mvc.perform(post("/api/v1/signup").with(csrf()).contentType(MediaType.APPLICATION_JSON).content("""
                        {"email":"%s","password":"correct-horse-battery","fullName":"Anna","workspaceName":"Kft."}""".formatted(Fixtures.uniqueEmail())))
                .andReturn().getResponse().getCookie("CALLFORGE_SESSION");
        String ws = JsonPath.read(mvc.perform(get("/api/v1/me").cookie(cookie)).andReturn().getResponse().getContentAsString(), "$.workspaces[0].id");

        mvc.perform(get("/api/v1/email/oauth/callback").param("code", "dev").param("state", "forged").cookie(cookie))
                .andExpect(status().isFound()).andExpect(header().string("Location", org.hamcrest.Matchers.endsWith("/settings?email=expired")));
        mvc.perform(post("/api/v1/email/connect/GMAIL").header("X-Workspace-Id", ws).cookie(cookie).with(csrf()))
                .andExpect(status().isBadRequest()); // not configured in tests

        String url = JsonPath.read(mvc.perform(post("/api/v1/email/connect/DEV").header("X-Workspace-Id", ws).cookie(cookie).with(csrf()))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "$.url");
        URI callback = URI.create(url);
        mvc.perform(get(callback.getPath() + "?" + callback.getRawQuery()).cookie(cookie))
                .andExpect(status().isFound()).andExpect(header().string("Location", org.hamcrest.Matchers.endsWith("/settings?email=connected")));
        mvc.perform(get("/api/v1/email/status").header("X-Workspace-Id", ws).cookie(cookie))
                .andExpect(jsonPath("$.account.provider").value("DEV")).andExpect(jsonPath("$.providers.GMAIL").value(false));
    }
}
