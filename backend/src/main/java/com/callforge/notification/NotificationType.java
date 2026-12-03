package com.callforge.notification;

/** What happened; the client renders the text from the type and its params. */
public enum NotificationType {
    TASK_ASSIGNED,
    TASK_DUE,
    LEADS_ASSIGNED,
    PROPOSAL_VIEWED,
    PROPOSAL_ACCEPTED,
    PROPOSAL_REJECTED,
    MEMBER_ADDED,
    AUTOMATION,
    EMAIL_REPLY,
    BILLING_PAYMENT_FAILED
}
