/**
 * Follow-up management: tasks and callbacks. Reacts to {@link com.callforge.calling.CallCompleted}
 * through the transactional outbox (Spring Modulith event publication registry), so a crash
 * between the call commit and task creation never loses a callback.
 */
@org.springframework.modulith.ApplicationModule(displayName = "Follow-ups")
package com.callforge.followup;
