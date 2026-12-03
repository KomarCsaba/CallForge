package com.callforge.workspace;

import java.util.UUID;

/** Published when an existing user is added to a workspace. */
public record MemberAdded(UUID workspaceId, String workspaceName, UUID userId, WorkspaceRole role, UUID addedBy) {
}
