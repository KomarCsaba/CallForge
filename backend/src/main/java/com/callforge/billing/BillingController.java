package com.callforge.billing;

import com.callforge.billing.BillingModel.BillingOverview;
import com.callforge.billing.BillingModel.CheckoutRequest;
import com.callforge.billing.BillingModel.RedirectView;
import com.callforge.workspace.WorkspaceAccess;
import io.swagger.v3.oas.annotations.Hidden;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;

@RestController
@RequestMapping("/api/v1")
class BillingController {

    private static final Logger log = LoggerFactory.getLogger(BillingController.class);

    private final Billing billing;
    private final StripeWebhooks webhooks;
    private final BillingSettings settings;

    BillingController(Billing billing, StripeWebhooks webhooks, BillingSettings settings) {
        this.billing = billing;
        this.webhooks = webhooks;
        this.settings = settings;
    }

    @GetMapping("/billing")
    BillingOverview overview(WorkspaceAccess access) {
        return billing.overview(access);
    }

    @PostMapping("/billing/checkout")
    RedirectView checkout(WorkspaceAccess access, @Valid @RequestBody CheckoutRequest body) {
        return billing.checkout(access, body.plan());
    }

    @PostMapping("/billing/portal")
    RedirectView portal(WorkspaceAccess access) {
        return billing.portal(access);
    }

    /** Stripe calls this; the signature over the raw body is the only authentication. */
    @Hidden
    @PostMapping("/public/webhooks/stripe")
    ResponseEntity<String> webhook(@RequestBody String payload,
                                   @RequestHeader(name = "Stripe-Signature", required = false) String signature) {
        if (!settings.enabled()) return ResponseEntity.notFound().build();
        if (!StripeSignature.valid(payload, signature, settings.webhookSecret, Instant.now())) {
            log.warn("Rejected a Stripe webhook with an invalid signature");
            return ResponseEntity.badRequest().body("invalid signature");
        }
        StripeWebhooks.Outcome outcome = webhooks.handle(payload);
        return ResponseEntity.ok(outcome.name().toLowerCase());
    }
}
