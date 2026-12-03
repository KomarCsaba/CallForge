package com.callforge.email;

import com.callforge.email.MailProvider.Type;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/** API types of the e-mail module. */
public final class EmailModel {

    private EmailModel() {
    }

    public enum MessageStatus { SCHEDULED, SENDING, SENT, FAILED, CANCELLED, RECEIVED }

    public enum Direction { OUTBOUND, INBOUND }

    public record AccountView(Type provider, String address, String status, @Nullable String lastError,
                              @Nullable Instant lastSyncedAt) {
    }

    /** Which providers the operator configured, and the user's connected mailbox in this workspace. */
    public record EmailStatus(Map<Type, Boolean> providers, @Nullable AccountView account) {
    }

    public record ConnectResponse(String url) {
    }

    public record SaveTemplate(@NotBlank @Size(max = 200) String name, @NotBlank @Size(max = 300) String subject,
                               @NotBlank @Size(max = 20000) String body) {
    }

    public record TemplateView(UUID id, String name, String subject, String body, Instant updatedAt) {
    }

    /**
     * {@code to} defaults to the lead's primary contact. Subject and body may contain
     * {{firstName}}, {{contactName}}, {{company}} and {{senderName}}. Without {@code sendAt} the
     * message is sent at once.
     */
    public record Compose(@Nullable @Email @Size(max = 320) String to, @NotBlank @Size(max = 300) String subject,
                          @NotBlank @Size(max = 20000) String body, @Nullable Instant sendAt, @Nullable Boolean stopOnReply) {
    }

    public record MessageView(UUID id, UUID leadId, Direction direction, @Nullable String fromAddress, String toAddress,
                              String subject, String body, MessageStatus status, @Nullable Instant scheduledAt,
                              @Nullable Instant sentAt, boolean stopOnReply, @Nullable String error,
                              @Nullable String cancelReason, @Nullable String senderName, Instant createdAt) {
    }
}
