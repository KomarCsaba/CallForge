package com.callforge.notification;

import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public record NotificationView(UUID id, UUID workspaceId, NotificationType type, Map<String, Object> params,
                               @Nullable String link, @Nullable String entityType, @Nullable UUID entityId,
                               @Nullable Instant readAt, Instant createdAt) {
}
