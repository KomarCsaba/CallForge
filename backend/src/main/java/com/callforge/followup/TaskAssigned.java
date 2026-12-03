package com.callforge.followup;

import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.UUID;

/** Published when a task is assigned to someone other than the person assigning it. */
public record TaskAssigned(UUID workspaceId, UUID taskId, UUID assignedTo, UUID assignedBy, String title, Instant dueAt,
                           @Nullable UUID leadId) {
}
