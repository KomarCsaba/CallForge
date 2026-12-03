package com.callforge.billing;

import jakarta.validation.constraints.NotNull;
import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.List;

/** API models of the billing module. */
public final class BillingModel {

    private BillingModel() {
    }

    public enum Status { NONE, TRIALING, ACTIVE, PAST_DUE, CANCELED, INCOMPLETE }

    public record PlanView(Plan plan, int monthlyPriceCents, String currency, @Nullable Integer maxLeads, int maxMembers,
                           List<String> features) {
    }

    public record Usage(long leads, @Nullable Integer maxLeads, long members, int maxMembers) {
    }

    /**
     * {@code enabled}: Stripe is configured. {@code enforced}: the plan's limits apply to this workspace
     * (billing enabled and not switched off for it by an operator).
     */
    public record BillingOverview(boolean enabled, boolean enforced, Plan plan, Status status, @Nullable Instant trialEndsAt,
                                  @Nullable Instant currentPeriodEnd, boolean cancelAtPeriodEnd, boolean trialAvailable,
                                  boolean hasCustomer, Usage usage, List<PlanView> plans) {
    }

    public record CheckoutRequest(@NotNull Plan plan) {
    }

    public record RedirectView(String url) {
    }
}
