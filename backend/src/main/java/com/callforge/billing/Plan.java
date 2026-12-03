package com.callforge.billing;

import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Set;

/** Subscription plans. Prices are shown in the app; what is charged is the Stripe price configured per plan. */
public enum Plan {
    FREE(0, 200, 1),
    PRO(1900, null, 1),
    TEAM(7900, null, 5);

    /** Features that need a paid plan (platform feature keys). */
    static final List<String> PAID_FEATURES = List.of("AUTOMATIONS", "EMAIL", "LEAD_DISCOVERY", "CLOUD_CALLING", "AI_ASSISTANT");

    private final int monthlyPriceCents;
    private final @Nullable Integer maxLeads;
    private final int maxMembers;

    Plan(int monthlyPriceCents, @Nullable Integer maxLeads, int maxMembers) {
        this.monthlyPriceCents = monthlyPriceCents;
        this.maxLeads = maxLeads;
        this.maxMembers = maxMembers;
    }

    public int monthlyPriceCents() {
        return monthlyPriceCents;
    }

    public @Nullable Integer maxLeads() {
        return maxLeads;
    }

    public int maxMembers() {
        return maxMembers;
    }

    Set<String> features() {
        return this == FREE ? Set.of() : Set.copyOf(PAID_FEATURES);
    }
}
