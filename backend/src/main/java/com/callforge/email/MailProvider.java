package com.callforge.email;

import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.List;

/** A mailbox service a user can connect: OAuth, sending and reading replies in a thread. */
interface MailProvider {

    enum Type { GMAIL, OUTLOOK, DEV }

    record Tokens(String accessToken, @Nullable String refreshToken, Instant expiresAt) {
    }

    record OutgoingMail(String from, @Nullable String fromName, String to, String subject, String body,
                        @Nullable String threadId) {
    }

    record Sent(String messageId, @Nullable String threadId) {
    }

    record Inbound(String messageId, String from, String subject, String body, Instant receivedAt) {
    }

    Type type();

    /** False when the operator has not configured credentials; the provider is then not offered. */
    boolean configured();

    String authorizationUrl(String state, String redirectUri);

    Tokens exchange(String code, String redirectUri);

    Tokens refresh(String refreshToken);

    /** The mailbox's own address. */
    String address(String accessToken);

    Sent send(String accessToken, OutgoingMail mail);

    /** Messages in the thread that were not sent from {@code ownAddress}. */
    List<Inbound> replies(String accessToken, String threadId, String ownAddress);
}
