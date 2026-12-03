package com.callforge.billing;

import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Stripe configuration. Billing is enabled only when the secret key, webhook secret and both prices are set. */
@Component
class BillingSettings {

    final String secretKey;
    final String webhookSecret;
    final String pricePro;
    final String priceTeam;
    final String apiBase;
    final int trialDays;
    final String publicBaseUrl;

    BillingSettings(@Value("${callforge.billing.stripe.secret-key:}") String secretKey,
                    @Value("${callforge.billing.stripe.webhook-secret:}") String webhookSecret,
                    @Value("${callforge.billing.stripe.price-pro:}") String pricePro,
                    @Value("${callforge.billing.stripe.price-team:}") String priceTeam,
                    @Value("${callforge.billing.stripe.api-base:https://api.stripe.com}") String apiBase,
                    @Value("${callforge.billing.trial-days:14}") int trialDays,
                    @Value("${callforge.public-base-url}") String publicBaseUrl) {
        this.secretKey = secretKey;
        this.webhookSecret = webhookSecret;
        this.pricePro = pricePro;
        this.priceTeam = priceTeam;
        this.apiBase = apiBase.replaceAll("/$", "");
        this.trialDays = trialDays;
        this.publicBaseUrl = publicBaseUrl.replaceAll("/$", "");
    }

    boolean enabled() {
        return !secretKey.isBlank() && !webhookSecret.isBlank() && !pricePro.isBlank() && !priceTeam.isBlank();
    }

    @Nullable String priceOf(Plan plan) {
        return switch (plan) {
            case FREE -> null;
            case PRO -> pricePro;
            case TEAM -> priceTeam;
        };
    }

    @Nullable Plan planOf(@Nullable String priceId) {
        if (priceId == null) return null;
        if (priceId.equals(pricePro)) return Plan.PRO;
        if (priceId.equals(priceTeam)) return Plan.TEAM;
        return null;
    }
}
