package com.callforge.workspace;

import java.util.UUID;

/** Published synchronously inside the creating transaction so modules can seed defaults. */
public record WorkspaceCreated(UUID workspaceId, UUID ownerId, String locale) {
}
