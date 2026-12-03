/**
 * Workspace: tenants (one per customer business), memberships, roles and the per-request
 * {@link com.callforge.workspace.WorkspaceAccess} used by every other module for tenant isolation
 * and authorization.
 */
@org.springframework.modulith.ApplicationModule(displayName = "Workspace")
package com.callforge.workspace;
