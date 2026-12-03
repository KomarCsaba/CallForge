/**
 * Platform administration for the operators of CallForge (not for customers): registered
 * workspaces and accounts, suspension, feature flags, support tickets and abuse reports, usage and
 * system health. Operators see aggregates, not customers' leads or calls, and every operator action
 * is written to the audit log of the workspace or account it affects.
 */
@org.springframework.modulith.ApplicationModule(displayName = "Platform administration")
package com.callforge.platform;
