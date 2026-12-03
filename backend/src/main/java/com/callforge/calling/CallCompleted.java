package com.callforge.calling;

import java.time.Instant;
import java.util.UUID;

/**
 * Published (after commit, via the event publication registry) when a call outcome is recorded.
 * {@code callbackAt} is set when the outcome asks for a callback.
 */
public record CallCompleted(UUID workspaceId, UUID callId, UUID leadId, UUID campaignId, UUID userId,
                            String outcomeCode, boolean reachedContact, boolean positive, Instant callbackAt,
                            String companyName, Instant completedAt) {
}
