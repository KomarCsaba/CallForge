package com.callforge.email;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.util.UriComponentsBuilder;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Development and test outbox ({@code callforge.email.dev-outbox=true}): connecting needs no real
 * mailbox, and "sent" messages only stay in the database. Never enable it in production.
 */
@Component
class DevOutboxProvider implements MailProvider {

    private final boolean enabled;
    private final Map<String, List<Inbound>> replies = new ConcurrentHashMap<>();

    DevOutboxProvider(@Value("${callforge.email.dev-outbox:false}") boolean enabled) {
        this.enabled = enabled;
    }

    @Override
    public Type type() {
        return Type.DEV;
    }

    @Override
    public boolean configured() {
        return enabled;
    }

    @Override
    public String authorizationUrl(String state, String redirectUri) {
        return UriComponentsBuilder.fromUriString(redirectUri).queryParam("code", "dev").queryParam("state", state)
                .encode().build().toUriString();
    }

    @Override
    public Tokens exchange(String code, String redirectUri) {
        return new Tokens("dev-token", "dev-refresh", Instant.now().plusSeconds(3600));
    }

    @Override
    public Tokens refresh(String refreshToken) {
        return new Tokens("dev-token", refreshToken, Instant.now().plusSeconds(3600));
    }

    /** The dev outbox has no mailbox of its own; the service uses the user's sign-in address. */
    @Override
    public String address(String accessToken) {
        return "";
    }

    @Override
    public Sent send(String accessToken, OutgoingMail mail) {
        if (mail.to().endsWith(".invalid")) throw new MailException("Recipient rejected (development outbox)");
        return new Sent("dev-" + UUID.randomUUID(), mail.threadId() != null ? mail.threadId() : "thread-" + UUID.randomUUID());
    }

    @Override
    public List<Inbound> replies(String accessToken, String threadId, String ownAddress) {
        return replies.getOrDefault(threadId, List.of());
    }

    /** Test hook: pretend the recipient answered in this thread. */
    void simulateReply(String threadId, String from, String body) {
        replies.computeIfAbsent(threadId, k -> new CopyOnWriteArrayList<>())
                .add(new Inbound("dev-reply-" + UUID.randomUUID(), from, "Re:", body, Instant.now()));
    }
}
