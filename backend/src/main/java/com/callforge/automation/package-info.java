/**
 * Automation: workspace rules of the form "when this happens, and these conditions hold, do these
 * actions". Runs are recorded with their outcome, retried with backoff, deduplicated per event,
 * rate limited per workspace and guarded against loops. Actions run with the permissions of the
 * member who created the rule.
 */
@org.springframework.modulith.ApplicationModule(displayName = "Automation")
package com.callforge.automation;
