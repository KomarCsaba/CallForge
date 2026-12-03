package com.callforge.email;

import com.callforge.email.EmailModel.Compose;
import com.callforge.email.EmailModel.ConnectResponse;
import com.callforge.email.EmailModel.EmailStatus;
import com.callforge.email.EmailModel.MessageView;
import com.callforge.email.EmailModel.SaveTemplate;
import com.callforge.email.EmailModel.TemplateView;
import com.callforge.email.MailProvider.Type;
import com.callforge.shared.UserPrincipal;
import com.callforge.workspace.WorkspaceAccess;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.io.Serializable;
import java.net.URI;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

@Tag(name = "E-mail")
@RestController
@RequestMapping("/api/v1")
class EmailController {

    private static final Logger log = LoggerFactory.getLogger(EmailController.class);
    private static final String STATE = "callforge.emailOAuth";
    private static final SecureRandom RANDOM = new SecureRandom();

    private final EmailService email;
    private final String publicBaseUrl;

    EmailController(EmailService email, @Value("${callforge.public-base-url}") String publicBaseUrl) {
        this.email = email;
        this.publicBaseUrl = publicBaseUrl.replaceAll("/$", "");
    }

    /** Kept in the session between the redirect to the provider and its callback. */
    record PendingConnection(String state, UUID workspaceId, UUID userId, Type provider, Instant expiresAt) implements Serializable {
    }

    @GetMapping("/email/status")
    EmailStatus status(WorkspaceAccess access) {
        return email.status(access);
    }

    @PostMapping("/email/connect/{provider}")
    ConnectResponse connect(WorkspaceAccess access, @PathVariable Type provider, HttpSession session) {
        String state = HexFormat.of().formatHex(bytes());
        ConnectResponse response = email.connect(access, provider, state);
        session.setAttribute(STATE, new PendingConnection(state, access.workspaceId(), access.userId(), provider,
                Instant.now().plusSeconds(600)));
        return response;
    }

    private static byte[] bytes() {
        byte[] b = new byte[24];
        RANDOM.nextBytes(b);
        return b;
    }

    /** The provider redirects the browser here; the user lands back in Settings. */
    @GetMapping("/email/oauth/callback")
    ResponseEntity<Void> callback(@AuthenticationPrincipal UserPrincipal user, @RequestParam(required = false) @Nullable String code,
                                  @RequestParam(required = false) @Nullable String state,
                                  @RequestParam(required = false) @Nullable String error, HttpSession session) {
        PendingConnection pending = (PendingConnection) session.getAttribute(STATE);
        session.removeAttribute(STATE);
        String result;
        if (pending == null || state == null || !pending.state().equals(state) || !pending.userId().equals(user.id())
                || pending.expiresAt().isBefore(Instant.now())) {
            result = "expired";
        } else if (error != null || code == null) {
            result = "denied";
        } else {
            try {
                email.completeConnection(pending.workspaceId(), pending.userId(), pending.provider(), code);
                result = "connected";
            } catch (RuntimeException e) {
                log.info("Mailbox connection failed: {}", e.getMessage());
                result = "failed";
            }
        }
        return ResponseEntity.status(HttpStatus.FOUND)
                .header(HttpHeaders.LOCATION, URI.create(publicBaseUrl + "/settings?email=" + result).toString()).build();
    }

    @DeleteMapping("/email/account")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void disconnect(WorkspaceAccess access) {
        email.disconnect(access);
    }

    @GetMapping("/email/templates")
    List<TemplateView> templates(WorkspaceAccess access) {
        return email.templates(access);
    }

    @PostMapping("/email/templates")
    @ResponseStatus(HttpStatus.CREATED)
    TemplateView createTemplate(WorkspaceAccess access, @Valid @RequestBody SaveTemplate body) {
        return email.saveTemplate(access, null, body);
    }

    @PutMapping("/email/templates/{id}")
    TemplateView updateTemplate(WorkspaceAccess access, @PathVariable UUID id, @Valid @RequestBody SaveTemplate body) {
        return email.saveTemplate(access, id, body);
    }

    @DeleteMapping("/email/templates/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void deleteTemplate(WorkspaceAccess access, @PathVariable UUID id) {
        email.deleteTemplate(access, id);
    }

    @GetMapping("/leads/{leadId}/emails")
    List<MessageView> forLead(WorkspaceAccess access, @PathVariable UUID leadId) {
        return email.forLead(access, leadId);
    }

    @PostMapping("/leads/{leadId}/emails")
    @ResponseStatus(HttpStatus.CREATED)
    MessageView compose(WorkspaceAccess access, @PathVariable UUID leadId, @Valid @RequestBody Compose body) {
        return email.compose(access, leadId, body);
    }

    @PostMapping("/emails/{id}/cancel")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void cancel(WorkspaceAccess access, @PathVariable UUID id) {
        email.cancel(access, id);
    }
}
