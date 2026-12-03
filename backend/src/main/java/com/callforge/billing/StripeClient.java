package com.callforge.billing;

import org.jspecify.annotations.Nullable;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.databind.JsonNode;

import java.util.UUID;

/** The few Stripe API calls CallForge makes, as form-encoded REST requests. */
@Component
class StripeClient {

    static final class StripeException extends RuntimeException {
        StripeException(String message) {
            super(message);
        }
    }

    private final BillingSettings settings;
    private final RestClient http;

    StripeClient(BillingSettings settings) {
        this.settings = settings;
        this.http = RestClient.builder().baseUrl(settings.apiBase)
                .defaultHeader("Authorization", "Bearer " + settings.secretKey)
                .defaultHeader("Stripe-Version", "2025-03-31.basil")
                .build();
    }

    String createCustomer(UUID workspaceId, String email, String name) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("email", email);
        form.add("name", name);
        form.add("metadata[workspace_id]", workspaceId.toString());
        return post("/v1/customers", form, "customer-" + workspaceId).path("id").asString();
    }

    String createCheckoutSession(UUID workspaceId, String customerId, String priceId, @Nullable Integer trialDays,
                                 String successUrl, String cancelUrl) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("mode", "subscription");
        form.add("customer", customerId);
        form.add("client_reference_id", workspaceId.toString());
        form.add("line_items[0][price]", priceId);
        form.add("line_items[0][quantity]", "1");
        form.add("subscription_data[metadata][workspace_id]", workspaceId.toString());
        if (trialDays != null && trialDays > 0) form.add("subscription_data[trial_period_days]", trialDays.toString());
        form.add("allow_promotion_codes", "true");
        form.add("success_url", successUrl);
        form.add("cancel_url", cancelUrl);
        return post("/v1/checkout/sessions", form, null).path("url").asString();
    }

    String createPortalSession(String customerId, String returnUrl) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("customer", customerId);
        form.add("return_url", returnUrl);
        return post("/v1/billing_portal/sessions", form, null).path("url").asString();
    }

    private JsonNode post(String path, MultiValueMap<String, String> form, @Nullable String idempotencyKey) {
        try {
            JsonNode body = http.post().uri(path).contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .headers(h -> { if (idempotencyKey != null) h.add("Idempotency-Key", idempotencyKey); })
                    .body(form).retrieve().body(JsonNode.class);
            if (body == null) throw new StripeException("Empty response from Stripe");
            return body;
        } catch (RestClientResponseException e) {
            throw new StripeException("Stripe refused the request (HTTP " + e.getStatusCode().value() + ")");
        }
    }
}
