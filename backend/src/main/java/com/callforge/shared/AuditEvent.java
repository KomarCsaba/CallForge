package com.callforge.shared;

import org.jspecify.annotations.Nullable;

import java.util.Map;
import java.util.UUID;

/**
 * Something worth recording in the audit log. Any module publishes it with Spring's
 * ApplicationEventPublisher; the compliance module stores it together with the request's
 * IP address and user agent, in the publisher's transaction when there is one.
 *
 * @param workspaceId null for account-level events such as logins
 * @param action      dotted lower-case name, e.g. {@code member.role_changed}
 */
public record AuditEvent(@Nullable UUID workspaceId, @Nullable UUID actorId, String action,
                         @Nullable String entityType, @Nullable UUID entityId, Map<String, ?> detail) {

    public static AuditEvent account(@Nullable UUID userId, String action, Map<String, ?> detail) {
        return new AuditEvent(null, userId, action, "user", userId, detail);
    }

    public static AuditEvent workspace(UUID workspaceId, @Nullable UUID actorId, String action,
                                       @Nullable String entityType, @Nullable UUID entityId, Map<String, ?> detail) {
        return new AuditEvent(workspaceId, actorId, action, entityType, entityId, detail);
    }
}
