package com.callforge.calling;

import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.UUID;

/**
 * Published (after commit, via the event publication registry) when a call outcome is recorded.
 * {@code callbackAt} is set when the outcome asks for a callback.
 */
public record CallCompleted(UUID workspaceId, UUID callId, UUID leadId, @Nullable UUID campaignId, UUID userId,
                            String outcomeCode, boolean reachedContact, boolean positive, @Nullable Instant callbackAt,
                            @Nullable String companyName, Instant completedAt) {
}
