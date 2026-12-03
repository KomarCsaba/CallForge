package com.callforge.followup;

import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.UUID;

/** Published once per task, shortly before it is due (see {@code TaskReminders}). */
public record TaskDue(UUID workspaceId, UUID taskId, UUID assignedTo, String title, Instant dueAt, @Nullable UUID leadId) {
}
