package com.callforge.workspace;

import java.util.EnumSet;
import java.util.Set;

import static com.callforge.workspace.WorkspaceRole.*;

/** Role-based permission matrix (see the "Team Management" section of the specification). */
public enum Permission {
    MANAGE_BILLING(OWNER),
    MANAGE_MEMBERS(OWNER, ADMIN),
    MANAGE_WORKSPACE(OWNER, ADMIN),
    MANAGE_CAMPAIGNS(OWNER, ADMIN, MANAGER),
    ASSIGN_LEADS(OWNER, ADMIN, MANAGER),
    MANAGE_ALL_LEADS(OWNER, ADMIN, MANAGER),
    MAKE_CALLS(OWNER, ADMIN, MANAGER, SALES_REP),
    MANAGE_OWN_LEADS(OWNER, ADMIN, MANAGER, SALES_REP),
    VIEW_TEAM_STATS(OWNER, ADMIN, MANAGER, VIEWER),
    MANAGE_AUTOMATIONS(OWNER, ADMIN, MANAGER),
    VIEW_DATA(OWNER, ADMIN, MANAGER, SALES_REP, VIEWER);

    private final Set<WorkspaceRole> roles;

    Permission(WorkspaceRole first, WorkspaceRole... rest) {
        this.roles = EnumSet.of(first, rest);
    }

    public boolean grantedTo(WorkspaceRole role) {
        return roles.contains(role);
    }
}
