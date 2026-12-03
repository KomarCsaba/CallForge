package com.callforge.billing;

import com.callforge.billing.BillingModel.Status;
import com.callforge.notification.NotificationType;
import com.callforge.notification.Notifications;
import com.callforge.shared.AuditEvent;
import com.callforge.workspace.MemberSummary;
import com.callforge.workspace.WorkspaceRole;
import com.callforge.workspace.Workspaces;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Applies Stripe webhook events to {@code subscriptions}. Each event id is recorded in the same transaction,
 * so a redelivered event changes nothing; subscription events older than the last one applied are ignored,
 * because Stripe does not guarantee delivery order.
 */
@Component
class StripeWebhooks {

    private static final Logger log = LoggerFactory.getLogger(StripeWebhooks.class);

    enum Outcome { APPLIED, DUPLICATE, IGNORED }

    private final JdbcClient jdbc;
    private final JsonMapper json;
    private final BillingSettings settings;
    private final Billing billing;
    private final Workspaces workspaces;
    private final Notifications notifications;
    private final ApplicationEventPublisher events;

    StripeWebhooks(JdbcClient jdbc, JsonMapper json, BillingSettings settings, Billing billing, Workspaces workspaces,
                   Notifications notifications, ApplicationEventPublisher events) {
        this.jdbc = jdbc;
        this.json = json;
        this.settings = settings;
        this.billing = billing;
        this.workspaces = workspaces;
        this.notifications = notifications;
        this.events = events;
    }

    @Transactional
    Outcome handle(String payload) {
        JsonNode event = json.readTree(payload);
        String id = event.path("id").asString("");
        String type = event.path("type").asString("");
        if (id.isEmpty() || type.isEmpty()) return Outcome.IGNORED;
        int fresh = jdbc.sql("insert into billing_events (id, type, received_at) values (?, ?, now()) on conflict (id) do nothing")
                .param(id).param(type).update();
        if (fresh == 0) return Outcome.DUPLICATE;
        Instant created = Instant.ofEpochSecond(event.path("created").asLong(Instant.now().getEpochSecond()));
        JsonNode object = event.path("data").path("object");
        UUID workspaceId = switch (type) {
            case "checkout.session.completed" -> checkoutCompleted(object);
            case "customer.subscription.created", "customer.subscription.updated", "customer.subscription.deleted",
                 "customer.subscription.paused", "customer.subscription.resumed" ->
                    subscriptionChanged(object, created, type.endsWith(".deleted"));
            case "invoice.payment_failed" -> paymentFailed(object);
            default -> null;
        };
        if (workspaceId != null) {
            jdbc.sql("update billing_events set workspace_id = ? where id = ?").param(workspaceId).param(id).update();
            return Outcome.APPLIED;
        }
        return Outcome.IGNORED;
    }

    private @Nullable UUID checkoutCompleted(JsonNode session) {
        UUID workspaceId = uuid(session.path("client_reference_id").asString(null));
        String customer = session.path("customer").asString(null);
        if (workspaceId == null || customer == null || !workspaceExists(workspaceId)) return null;
        jdbc.sql("""
                        insert into subscriptions (workspace_id, plan, status, stripe_customer_id, stripe_subscription_id, updated_at)
                        values (?, 'FREE', 'INCOMPLETE', ?, ?, now())
                        on conflict (workspace_id) do update
                           set stripe_customer_id = excluded.stripe_customer_id,
                               stripe_subscription_id = coalesce(subscriptions.stripe_subscription_id, excluded.stripe_subscription_id),
                               updated_at = now()
                        """)
                .param(workspaceId).param(customer).param(session.path("subscription").asString(null)).update();
        return workspaceId;
    }

    private @Nullable UUID subscriptionChanged(JsonNode sub, Instant eventCreated, boolean deleted) {
        String customer = sub.path("customer").asString(null);
        UUID workspaceId = uuid(sub.path("metadata").path("workspace_id").asString(null));
        if (workspaceId == null && customer != null) workspaceId = byCustomer(customer);
        if (workspaceId == null || !workspaceExists(workspaceId)) {
            log.warn("Stripe subscription {} has no known workspace", sub.path("id").asString(""));
            return null;
        }
        Billing.Subscription before = billing.subscription(workspaceId);
        JsonNode item = sub.path("items").path("data").path(0);
        Plan plan = settings.planOf(item.path("price").path("id").asString(null));
        if (plan == null) plan = before.plan();
        Status status = deleted ? Status.CANCELED : status(sub.path("status").asString(""));
        long periodEnd = sub.has("current_period_end") ? sub.path("current_period_end").asLong(0) : item.path("current_period_end").asLong(0);
        long trialEnd = sub.path("trial_end").asLong(0);
        int updated = jdbc.sql("""
                        insert into subscriptions (workspace_id, plan, status, stripe_customer_id, stripe_subscription_id, trial_ends_at,
                                                   current_period_end, cancel_at_period_end, trial_used, last_event_at, updated_at)
                        values (:ws, :plan, :status, :customer, :sub, :trialEnd, :periodEnd, :cancel, :trialUsed, :eventAt, now())
                        on conflict (workspace_id) do update
                           set plan = excluded.plan, status = excluded.status,
                               stripe_customer_id = coalesce(excluded.stripe_customer_id, subscriptions.stripe_customer_id),
                               stripe_subscription_id = excluded.stripe_subscription_id, trial_ends_at = excluded.trial_ends_at,
                               current_period_end = excluded.current_period_end, cancel_at_period_end = excluded.cancel_at_period_end,
                               trial_used = subscriptions.trial_used or excluded.trial_used,
                               last_event_at = excluded.last_event_at, updated_at = now()
                         where subscriptions.last_event_at is null or subscriptions.last_event_at <= excluded.last_event_at
                        """)
                .param("ws", workspaceId).param("plan", plan.name()).param("status", status.name()).param("customer", customer)
                .param("sub", sub.path("id").asString(null))
                .param("trialEnd", trialEnd > 0 ? Timestamp.from(Instant.ofEpochSecond(trialEnd)) : null)
                .param("periodEnd", periodEnd > 0 ? Timestamp.from(Instant.ofEpochSecond(periodEnd)) : null)
                .param("cancel", sub.path("cancel_at_period_end").asBoolean(false))
                .param("trialUsed", trialEnd > 0 || status == Status.TRIALING)
                .param("eventAt", Timestamp.from(eventCreated)).update();
        if (updated == 0) return workspaceId; // an older event arriving late
        Billing.Subscription after = billing.subscription(workspaceId);
        if (before.effectivePlan() != after.effectivePlan() || before.status() != after.status()) {
            events.publishEvent(AuditEvent.workspace(workspaceId, null, "billing.subscription_changed", "subscription", null,
                    Map.of("plan", after.effectivePlan().name(), "status", after.status().name(),
                            "previousPlan", before.effectivePlan().name())));
        }
        return workspaceId;
    }

    private @Nullable UUID paymentFailed(JsonNode invoice) {
        String customer = invoice.path("customer").asString(null);
        UUID workspaceId = customer == null ? null : byCustomer(customer);
        if (workspaceId == null) return null;
        jdbc.sql("update subscriptions set status = 'PAST_DUE', updated_at = now() where workspace_id = ? and status in ('ACTIVE', 'TRIALING')")
                .param(workspaceId).update();
        String invoiceId = invoice.path("id").asString("");
        for (MemberSummary m : workspaces.members(workspaceId)) {
            if (m.role() != WorkspaceRole.OWNER) continue;
            notifications.notify(workspaceId, m.userId(), NotificationType.BILLING_PAYMENT_FAILED,
                    Map.of("attempt", invoice.path("attempt_count").asInt(1)), "/settings#billing", "subscription", null,
                    "invoice-failed:" + invoiceId + ":" + invoice.path("attempt_count").asInt(1));
        }
        events.publishEvent(AuditEvent.workspace(workspaceId, null, "billing.payment_failed", "subscription", null,
                Map.of("invoice", invoiceId)));
        return workspaceId;
    }

    static Status status(String stripeStatus) {
        return switch (stripeStatus) {
            case "trialing" -> Status.TRIALING;
            case "active" -> Status.ACTIVE;
            case "past_due" -> Status.PAST_DUE;
            case "incomplete" -> Status.INCOMPLETE;
            default -> Status.CANCELED; // canceled, unpaid, incomplete_expired, paused: access to the paid plan ends
        };
    }

    private @Nullable UUID byCustomer(String customer) {
        return jdbc.sql("select workspace_id from subscriptions where stripe_customer_id = ?").param(customer)
                .query(UUID.class).optional().orElse(null);
    }

    private boolean workspaceExists(UUID workspaceId) {
        return jdbc.sql("select count(*) from workspaces where id = ?").param(workspaceId).query(Integer.class).single() > 0;
    }

    private static @Nullable UUID uuid(@Nullable String s) {
        if (s == null) return null;
        try {
            return UUID.fromString(s);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
