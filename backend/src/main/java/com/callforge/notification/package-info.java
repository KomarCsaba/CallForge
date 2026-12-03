/**
 * Notifications: in-app notifications for task assignments and reminders, lead assignments,
 * proposal activity and workspace membership, plus a live Server-Sent Events stream that also
 * carries workspace activity (e.g. "a call was logged") so dashboards refresh without polling.
 */
@org.springframework.modulith.ApplicationModule(displayName = "Notifications")
package com.callforge.notification;
