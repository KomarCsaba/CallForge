package com.callforge.workspace;

import java.util.UUID;

public record WorkspaceSummary(UUID id, String name, String defaultRegion, String currency, String timezone,
                               WorkspaceRole role) {
}
