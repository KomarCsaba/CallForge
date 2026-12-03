package com.callforge.lead;

import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.UUID;

/** Published synchronously after an import so the calling module can enqueue the leads. */
public record LeadsImported(UUID workspaceId, UUID userId, @Nullable UUID campaignId, List<UUID> leadIds) {
}
