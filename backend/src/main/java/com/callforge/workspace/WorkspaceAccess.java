package com.callforge.workspace;

import com.callforge.shared.ForbiddenException;

import java.util.UUID;

/**
 * The verified (workspace, user, role) triple of the current request. Controllers declare it as
 * a parameter; it is resolved from the {@code X-Workspace-Id} header after checking membership.
 * Every repository query in the business modules is scoped by {@link #workspaceId()}.
 */
public record WorkspaceAccess(UUID workspaceId, UUID userId, WorkspaceRole role,
                              String defaultRegion, String currency, String timezone) {

    public static final String HEADER = "X-Workspace-Id";

    public boolean can(Permission permission) {
        return permission.grantedTo(role);
    }

    public WorkspaceAccess require(Permission permission) {
        if (!can(permission)) {
            throw new ForbiddenException("Missing permission: " + permission);
        }
        return this;
    }
}
