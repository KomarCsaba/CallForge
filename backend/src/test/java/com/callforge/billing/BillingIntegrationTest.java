package com.callforge.billing;

import com.callforge.billing.BillingModel.Status;
import com.callforge.platform.Feature;
import com.callforge.platform.FeatureFlags;
import com.callforge.shared.ForbiddenException;
import com.callforge.support.Fixtures;
import com.callforge.support.IntegrationTest;
import com.callforge.workspace.WorkspaceAccess;
import com.callforge.workspace.WorkspaceRole;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@AutoConfigureMockMvc
class BillingIntegrationTest extends IntegrationTest {

    static final String WEBHOOK_SECRET = "whsec_test";
    static final List<String> STRIPE_REQUESTS = new CopyOnWriteArrayList<>();
    static final AtomicInteger CUSTOMERS = new AtomicInteger();
    static final HttpServer STRIPE = fakeStripe();

    static HttpServer fakeStripe() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
            server.createContext("/", exchange -> {
                String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                String path = exchange.getRequestURI().getPath();
                STRIPE_REQUESTS.add(path + "?" + URLDecoder.decode(body, StandardCharsets.UTF_8));
                String response = switch (path) {
                    case "/v1/customers" -> "{\"id\":\"cus_" + CUSTOMERS.incrementAndGet() + "_" + UUID.randomUUID() + "\"}";
                    case "/v1/checkout/sessions" -> "{\"id\":\"cs_1\",\"url\":\"https://checkout.stripe.test/cs_1\"}";
                    case "/v1/billing_portal/sessions" -> "{\"id\":\"bps_1\",\"url\":\"https://billing.stripe.test/p_1\"}";
                    default -> null;
                };
                byte[] bytes = (response == null ? "{}" : response).getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(response == null ? 404 : 200, bytes.length);
                exchange.getResponseBody().write(bytes);
                exchange.close();
            });
            server.start();
            return server;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @DynamicPropertySource
    static void stripe(DynamicPropertyRegistry registry) {
        registry.add("callforge.billing.stripe.secret-key", () -> "sk_test_x");
        registry.add("callforge.billing.stripe.webhook-secret", () -> WEBHOOK_SECRET);
        registry.add("callforge.billing.stripe.price-pro", () -> "price_pro");
        registry.add("callforge.billing.stripe.price-team", () -> "price_team");
        registry.add("callforge.billing.stripe.api-base", () -> "http://127.0.0.1:" + STRIPE.getAddress().getPort());
    }

    @AfterAll
    static void stop() {
        STRIPE.stop(0);
    }

    @Autowired Fixtures fixtures;
    @Autowired Billing billing;
    @Autowired FeatureFlags features;
    @Autowired JdbcClient jdbc;
    @Autowired MockMvc mvc;

    private static final AtomicInteger EVENTS = new AtomicInteger();

    private static String subscriptionEvent(String type, UUID workspaceId, String status, String price, long created) {
        return """
                {"id":"evt_%d_%s","type":"%s","created":%d,"data":{"object":{
                  "id":"sub_%s","object":"subscription","customer":"cus_ws_%s","status":"%s","cancel_at_period_end":false,
                  "trial_end":%s,"metadata":{"workspace_id":"%s"},
                  "items":{"data":[{"price":{"id":"%s"},"current_period_end":%d}]}}}}
                """.formatted(EVENTS.incrementAndGet(), UUID.randomUUID(), type, created, workspaceId, workspaceId, status,
                status.equals("trialing") ? String.valueOf(created + 14 * 86400) : "null", workspaceId, price, created + 30 * 86400);
    }

    private String deliver(String payload) throws Exception {
        long t = Instant.now().getEpochSecond();
        String signature = "t=" + t + ",v1=" + StripeSignature.sign(t + "." + payload, WEBHOOK_SECRET);
        return mvc.perform(post("/api/v1/public/webhooks/stripe").contentType(MediaType.APPLICATION_JSON)
                        .header("Stripe-Signature", signature).content(payload))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }

    @Test
    void signatureVerificationRefusesTamperingReplaysAndMissingHeaders() {
        Instant now = Instant.now();
        String payload = "{\"id\":\"evt_1\"}";
        long t = now.getEpochSecond();
        String good = StripeSignature.sign(t + "." + payload, WEBHOOK_SECRET);
        assertThat(StripeSignature.valid(payload, "t=" + t + ",v1=" + good, WEBHOOK_SECRET, now)).isTrue();
        assertThat(StripeSignature.valid(payload, "t=" + t + ",v1=deadbeef,v1=" + good, WEBHOOK_SECRET, now)).isTrue();
        assertThat(StripeSignature.valid(payload + " ", "t=" + t + ",v1=" + good, WEBHOOK_SECRET, now)).isFalse();
        assertThat(StripeSignature.valid(payload, "t=" + t + ",v1=" + good, "whsec_other", now)).isFalse();
        assertThat(StripeSignature.valid(payload, "t=" + t + ",v1=" + good, WEBHOOK_SECRET, now.plusSeconds(600))).isFalse();
        assertThat(StripeSignature.valid(payload, "v1=" + good, WEBHOOK_SECRET, now)).isFalse();
        assertThat(StripeSignature.valid(payload, null, WEBHOOK_SECRET, now)).isFalse();
    }

    @Test
    void webhookRejectsBadSignatures() throws Exception {
        mvc.perform(post("/api/v1/public/webhooks/stripe").contentType(MediaType.APPLICATION_JSON)
                        .header("Stripe-Signature", "t=" + Instant.now().getEpochSecond() + ",v1=00").content("{}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void freePlanLimitsLeadsSeatsAndPaidFeatures() {
        WorkspaceAccess access = fixtures.newWorkspace();
        assertThat(billing.lockedFeatures(access.workspaceId())).contains("AUTOMATIONS", "EMAIL", "LEAD_DISCOVERY");
        assertThatThrownBy(() -> features.require(access.workspaceId(), Feature.AUTOMATIONS))
                .isInstanceOfSatisfying(ForbiddenException.class, e -> assertThat(e.code()).isEqualTo("plan-upgrade-required"));
        assertThat(features.isEnabled(access.workspaceId(), Feature.PROPOSALS)).isTrue();
        assertThatThrownBy(() -> fixtures.addMember(access, WorkspaceRole.SALES_REP))
                .isInstanceOfSatisfying(ForbiddenException.class, e -> assertThat(e.code()).isEqualTo("plan-limit-seats"));

        for (int i = 0; i < 200; i++) fixtures.lead(access, "Cég " + i, Fixtures.nextPhone());
        assertThat(billing.remainingLeads(access.workspaceId())).isZero();
        assertThatThrownBy(() -> fixtures.lead(access, "One too many", Fixtures.nextPhone()))
                .isInstanceOfSatisfying(ForbiddenException.class, e -> assertThat(e.code()).isEqualTo("plan-limit-leads"));
        assertThat(billing.overview(access).usage().leads()).isEqualTo(200);

        // An operator can exempt a workspace from billing, e.g. a partner.
        jdbc.sql("insert into workspace_features (workspace_id, key, enabled, updated_at) values (?, 'BILLING', false, now())")
                .param(access.workspaceId()).update();
        assertThat(billing.remainingLeads(access.workspaceId())).isEqualTo(Integer.MAX_VALUE);
        assertThat(features.isEnabled(access.workspaceId(), Feature.AUTOMATIONS)).isTrue();
    }

    @Test
    void checkoutCreatesTheCustomerOnceAndOffersTheTrialOnce() {
        WorkspaceAccess access = fixtures.newWorkspace();
        STRIPE_REQUESTS.clear();
        assertThat(billing.checkout(access, Plan.TEAM).url()).isEqualTo("https://checkout.stripe.test/cs_1");
        assertThat(billing.checkout(access, Plan.PRO).url()).isEqualTo("https://checkout.stripe.test/cs_1");
        assertThat(STRIPE_REQUESTS).filteredOn(r -> r.startsWith("/v1/customers")).hasSize(1);
        List<String> sessions = STRIPE_REQUESTS.stream().filter(r -> r.startsWith("/v1/checkout/sessions")).toList();
        assertThat(sessions.getFirst()).contains("line_items[0][price]=price_team", "client_reference_id=" + access.workspaceId(),
                "subscription_data[trial_period_days]=14", "subscription_data[metadata][workspace_id]=" + access.workspaceId());
        assertThat(sessions.get(1)).contains("price_pro");
        assertThat(billing.overview(access).hasCustomer()).isTrue();

        // Members other than the owner cannot start a payment.
        jdbc.sql("insert into workspace_features (workspace_id, key, enabled, updated_at) values (?, 'BILLING', false, now())")
                .param(access.workspaceId()).update();
        WorkspaceAccess rep = fixtures.addMember(access, WorkspaceRole.ADMIN);
        assertThatThrownBy(() -> billing.checkout(rep, Plan.PRO)).isInstanceOf(ForbiddenException.class);
    }

    @Test
    void webhooksMirrorTheSubscriptionIdempotentlyAndInOrder() throws Exception {
        WorkspaceAccess access = fixtures.newWorkspace();
        UUID ws = access.workspaceId();
        long now = Instant.now().getEpochSecond();

        String created = subscriptionEvent("customer.subscription.created", ws, "trialing", "price_team", now - 100);
        assertThat(deliver(created)).isEqualTo("applied");
        assertThat(deliver(created)).isEqualTo("duplicate");
        Billing.Subscription s = billing.subscription(ws);
        assertThat(s.plan()).isEqualTo(Plan.TEAM);
        assertThat(s.status()).isEqualTo(Status.TRIALING);
        assertThat(s.trialUsed()).isTrue();
        assertThat(s.customerId()).isEqualTo("cus_ws_" + ws);
        assertThat(billing.lockedFeatures(ws)).isEmpty();
        fixtures.addMember(access, WorkspaceRole.SALES_REP);
        assertThat(billing.overview(access).trialAvailable()).isFalse();

        // A payment fails: the plan stays while Stripe retries, owners are told.
        deliver("""
                {"id":"evt_fail_%s","type":"invoice.payment_failed","created":%d,"data":{"object":{
                 "id":"in_1","customer":"cus_ws_%s","attempt_count":1}}}""".formatted(UUID.randomUUID(), now - 50, ws));
        assertThat(billing.subscription(ws).status()).isEqualTo(Status.PAST_DUE);
        assertThat(billing.subscription(ws).effectivePlan()).isEqualTo(Plan.TEAM);
        assertThat(jdbc.sql("select count(*) from notifications where workspace_id = ? and type = 'BILLING_PAYMENT_FAILED'")
                .param(ws).query(Integer.class).single()).isEqualTo(1);

        // Cancelled: back to Free. A late "updated" event from before the cancellation changes nothing.
        deliver(subscriptionEvent("customer.subscription.deleted", ws, "canceled", "price_team", now));
        deliver(subscriptionEvent("customer.subscription.updated", ws, "active", "price_team", now - 10));
        s = billing.subscription(ws);
        assertThat(s.status()).isEqualTo(Status.CANCELED);
        assertThat(s.effectivePlan()).isEqualTo(Plan.FREE);
        assertThat(billing.lockedFeatures(ws)).contains("AUTOMATIONS");

        // An event for an unknown workspace is acknowledged but ignored.
        assertThat(deliver(subscriptionEvent("customer.subscription.updated", UUID.randomUUID(), "active", "price_pro", now)))
                .isEqualTo("ignored");
    }
}
