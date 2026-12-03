package com.callforge.billing;

import com.callforge.billing.BillingModel.BillingOverview;
import com.callforge.billing.BillingModel.PlanView;
import com.callforge.billing.BillingModel.RedirectView;
import com.callforge.billing.BillingModel.Status;
import com.callforge.billing.BillingModel.Usage;
import com.callforge.identity.UserAccounts;
import com.callforge.identity.UserSummary;
import com.callforge.platform.Feature;
import com.callforge.platform.FeatureFlags;
import com.callforge.shared.AuditEvent;
import com.callforge.shared.BadRequestException;
import com.callforge.shared.ConflictException;
import com.callforge.shared.ForbiddenException;
import com.callforge.shared.PlanLimits;
import com.callforge.workspace.Permission;
import com.callforge.workspace.WorkspaceAccess;
import com.callforge.workspace.Workspaces;
import org.jspecify.annotations.Nullable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Public API of the billing module: the workspace's plan, upgrading through Stripe, and plan limits. */
@Service
public class Billing implements PlanLimits {

    record Subscription(Plan plan, Status status, @Nullable String customerId, @Nullable String subscriptionId,
                        @Nullable Instant trialEndsAt, @Nullable Instant currentPeriodEnd, boolean cancelAtPeriodEnd,
                        boolean trialUsed) {

        static final Subscription NONE = new Subscription(Plan.FREE, Status.NONE, null, null, null, null, false, false);

        /** The plan that applies: a paid plan while the subscription is active, in trial, or retrying a payment. */
        Plan effectivePlan() {
            return status == Status.ACTIVE || status == Status.TRIALING || status == Status.PAST_DUE ? plan : Plan.FREE;
        }
    }

    private final JdbcClient jdbc;
    private final BillingSettings settings;
    private final StripeClient stripe;
    private final FeatureFlags features;
    private final Workspaces workspaces;
    private final UserAccounts users;
    private final ApplicationEventPublisher events;

    Billing(JdbcClient jdbc, BillingSettings settings, StripeClient stripe, FeatureFlags features, Workspaces workspaces,
            UserAccounts users, ApplicationEventPublisher events) {
        this.jdbc = jdbc;
        this.settings = settings;
        this.stripe = stripe;
        this.features = features;
        this.workspaces = workspaces;
        this.users = users;
        this.events = events;
    }

    Subscription subscription(UUID workspaceId) {
        return jdbc.sql("select * from subscriptions where workspace_id = ?").param(workspaceId)
                .query((rs, i) -> new Subscription(Plan.valueOf(rs.getString("plan")), Status.valueOf(rs.getString("status")),
                        rs.getString("stripe_customer_id"), rs.getString("stripe_subscription_id"),
                        instant(rs.getTimestamp("trial_ends_at")), instant(rs.getTimestamp("current_period_end")),
                        rs.getBoolean("cancel_at_period_end"), rs.getBoolean("trial_used")))
                .optional().orElse(Subscription.NONE);
    }

    private static @Nullable Instant instant(@Nullable Timestamp t) {
        return t == null ? null : t.toInstant();
    }

    /** Whether the plan's limits apply: Stripe is configured and an operator has not switched billing off. */
    boolean enforced(UUID workspaceId) {
        return settings.enabled() && features.isSwitchedOn(workspaceId, Feature.BILLING);
    }

    private Plan limitingPlan(UUID workspaceId) {
        return subscription(workspaceId).effectivePlan();
    }

    // ------------------------------------------------------------------ PlanLimits

    @Override
    public int remainingLeads(UUID workspaceId) {
        if (!enforced(workspaceId)) return Integer.MAX_VALUE;
        Integer max = limitingPlan(workspaceId).maxLeads();
        if (max == null) return Integer.MAX_VALUE;
        return (int) Math.max(max - leadCount(workspaceId), 0);
    }

    @Override
    public void requireSeat(UUID workspaceId) {
        if (!enforced(workspaceId)) return;
        if (memberCount(workspaceId) >= limitingPlan(workspaceId).maxMembers()) {
            throw new ForbiddenException("plan-limit-seats", "Your plan has no free seat. Upgrade to add more members.");
        }
    }

    @Override
    public Set<String> lockedFeatures(UUID workspaceId) {
        if (!enforced(workspaceId)) return Set.of();
        Set<String> locked = new LinkedHashSet<>(Plan.PAID_FEATURES);
        locked.removeAll(limitingPlan(workspaceId).features());
        return locked;
    }

    private long leadCount(UUID workspaceId) {
        return jdbc.sql("select count(*) from leads where workspace_id = ? and archived_at is null").param(workspaceId)
                .query(Long.class).single();
    }

    private long memberCount(UUID workspaceId) {
        return jdbc.sql("select count(*) from workspace_members where workspace_id = ?").param(workspaceId)
                .query(Long.class).single();
    }

    // ------------------------------------------------------------------ overview and Stripe redirects

    public BillingOverview overview(WorkspaceAccess access) {
        access.require(Permission.VIEW_DATA);
        Subscription s = subscription(access.workspaceId());
        Plan plan = s.effectivePlan();
        List<PlanView> plans = Arrays.stream(Plan.values())
                .map(p -> new PlanView(p, p.monthlyPriceCents(), "USD", p.maxLeads(), p.maxMembers(), List.copyOf(p.features())
                        .stream().sorted().toList()))
                .toList();
        return new BillingOverview(settings.enabled(), enforced(access.workspaceId()), plan, s.status(), s.trialEndsAt(),
                s.currentPeriodEnd(), s.cancelAtPeriodEnd(), !s.trialUsed() && settings.trialDays > 0, s.customerId() != null,
                new Usage(leadCount(access.workspaceId()), plan.maxLeads(), memberCount(access.workspaceId()), plan.maxMembers()),
                plans);
    }

    /** A Stripe Checkout page for upgrading to a paid plan; with a running subscription, the Customer Portal instead. */
    public RedirectView checkout(WorkspaceAccess access, Plan plan) {
        access.require(Permission.MANAGE_BILLING);
        requireEnabled();
        if (plan == Plan.FREE) throw new BadRequestException("Downgrade to Free by cancelling in the billing portal");
        Subscription s = subscription(access.workspaceId());
        if (s.effectivePlan() != Plan.FREE && s.customerId() != null) {
            return portal(access);
        }
        String customer = s.customerId() != null ? s.customerId() : createCustomer(access);
        String url = stripe.createCheckoutSession(access.workspaceId(), customer, settings.priceOf(plan),
                s.trialUsed() ? null : settings.trialDays, settings.publicBaseUrl + "/settings?billing=success#billing",
                settings.publicBaseUrl + "/settings?billing=cancelled#billing");
        events.publishEvent(AuditEvent.workspace(access.workspaceId(), access.userId(), "billing.checkout_started", "subscription",
                null, Map.of("plan", plan.name())));
        return new RedirectView(url);
    }

    public RedirectView portal(WorkspaceAccess access) {
        access.require(Permission.MANAGE_BILLING);
        requireEnabled();
        String customer = Optional.ofNullable(subscription(access.workspaceId()).customerId())
                .orElseThrow(() -> new ConflictException("This workspace has no billing account yet"));
        return new RedirectView(stripe.createPortalSession(customer, settings.publicBaseUrl + "/settings#billing"));
    }

    private void requireEnabled() {
        if (!settings.enabled()) throw new ConflictException("Billing is not configured on this server");
    }

    private String createCustomer(WorkspaceAccess access) {
        UserSummary owner = users.findById(access.userId()).orElseThrow();
        String name = workspaces.forUser(access.userId()).stream().filter(w -> w.id().equals(access.workspaceId()))
                .findFirst().map(w -> w.name()).orElse(owner.fullName());
        String customer = stripe.createCustomer(access.workspaceId(), owner.email(), name);
        jdbc.sql("""
                        insert into subscriptions (workspace_id, plan, status, stripe_customer_id, updated_at)
                        values (?, 'FREE', 'NONE', ?, now())
                        on conflict (workspace_id) do update set stripe_customer_id = excluded.stripe_customer_id, updated_at = now()
                        """).param(access.workspaceId()).param(customer).update();
        return customer;
    }
}
