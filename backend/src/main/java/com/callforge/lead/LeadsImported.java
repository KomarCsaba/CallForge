package com.callforge.lead;

import java.util.List;
import java.util.UUID;

/** Published synchronously after an import so the calling module can enqueue the leads. */
public record LeadsImported(UUID workspaceId, UUID userId, UUID campaignId, List<UUID> leadIds) {
}
