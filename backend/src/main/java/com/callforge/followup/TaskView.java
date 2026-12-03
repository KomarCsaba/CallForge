package com.callforge.followup;

import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.UUID;

public record TaskView(UUID id, @Nullable UUID leadId, UUID assignedTo, TaskType type, String title, Instant dueAt,
                       @Nullable Instant completedAt, @Nullable UUID sourceCallId, boolean overdue) {
}
