package com.callforge.workspace;

import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.UUID;

public record WorkspaceSummary(UUID id, String name, String defaultRegion, String currency, String timezone,
                               WorkspaceRole role, @Nullable Instant suspendedAt) {
}
