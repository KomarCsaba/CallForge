package com.callforge.followup;

import java.time.Instant;
import java.util.UUID;

public record TaskView(UUID id, UUID leadId, UUID assignedTo, TaskType type, String title, Instant dueAt,
                       Instant completedAt, UUID sourceCallId, boolean overdue) {
}
