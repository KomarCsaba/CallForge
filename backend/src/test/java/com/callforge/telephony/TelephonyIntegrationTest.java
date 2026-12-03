package com.callforge.telephony;

import com.callforge.calling.CallMode;
import com.callforge.calling.CallOutcomes;
import com.callforge.calling.CallingEngine;
import com.callforge.calling.CallingEngine.CallView;
import com.callforge.calling.CallingEngine.CompleteCall;
import com.callforge.calling.CallingEngine.StartCall;
import com.callforge.shared.ForbiddenException;
import com.callforge.support.Fixtures;
import com.callforge.support.IntegrationTest;
import com.callforge.workspace.WorkspaceAccess;
import com.callforge.workspace.WorkspaceRole;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@AutoConfigureMockMvc
class TelephonyIntegrationTest extends IntegrationTest {

    static final String AUTH_TOKEN = "twilio-auth-token";
    static final String BASE = "https://callforge.test";

    @DynamicPropertySource
    static void twilio(DynamicPropertyRegistry registry) {
        registry.add("callforge.telephony.twilio.account-sid", () -> "AC123");
        registry.add("callforge.telephony.twilio.auth-token", () -> AUTH_TOKEN);
        registry.add("callforge.telephony.twilio.api-key-sid", () -> "SK123");
        registry.add("callforge.telephony.twilio.api-key-secret", () -> "api-key-secret");
        registry.add("callforge.telephony.twilio.twiml-app-sid", () -> "AP123");
        registry.add("callforge.telephony.twilio.caller-id", () -> "+3615550000");
        registry.add("callforge.public-base-url", () -> BASE);
    }

    @Autowired Fixtures fixtures;
    @Autowired CloudCalling cloud;
    @Autowired CallingEngine calling;
    @Autowired CallOutcomes outcomes;
    @Autowired JsonMapper json;
    @Autowired JdbcClient jdbc;
    @Autowired MockMvc mvc;

    private CallView cloudCall(WorkspaceAccess access, String phone) {
        UUID lead = fixtures.lead(access, "Felhő Kft.", phone);
        return calling.startCall(access, new StartCall(lead, null, null, phone, CallMode.CLOUD));
    }

    private String webhook(String path, Map<String, String> params, boolean sign, int expectedStatus) throws Exception {
        String url = BASE + "/api/v1/public/webhooks/twilio/" + path;
        MockHttpServletRequestBuilder request = post("/api/v1/public/webhooks/twilio/" + path);
        params.forEach(request::param);
        request.header("X-Twilio-Signature", sign ? TwilioCrypto.signature(AUTH_TOKEN, url, params) : "bogus");
        return mvc.perform(request).andExpect(status().is(expectedStatus)).andReturn().getResponse().getContentAsString();
    }

    private Map<String, String> voiceParams(CallView call, UUID userId, String callSid) {
        Map<String, String> p = new LinkedHashMap<>();
        p.put("CallSid", callSid);
        p.put("From", "client:" + CloudCalling.identity(userId));
        p.put("To", "+15550001111"); // what the browser claims; never used
        p.put("CallId", call.id().toString());
        return p;
    }

    @Test
    void accessTokenIsASignedVoiceGrantForTheUser() {
        WorkspaceAccess access = fixtures.newWorkspace();
        var token = cloud.token(access);
        String[] parts = token.token().split("\\.");
        assertThat(parts).hasSize(3);
        Base64.Decoder dec = Base64.getUrlDecoder();
        JsonNode header = json.readTree(new String(dec.decode(parts[0]), StandardCharsets.UTF_8));
        JsonNode payload = json.readTree(new String(dec.decode(parts[1]), StandardCharsets.UTF_8));
        assertThat(header.path("cty").asString()).isEqualTo("twilio-fpa;v=1");
        assertThat(payload.path("iss").asString()).isEqualTo("SK123");
        assertThat(payload.path("sub").asString()).isEqualTo("AC123");
        assertThat(payload.path("grants").path("identity").asString()).isEqualTo(token.identity());
        assertThat(payload.path("grants").path("voice").path("outgoing").path("application_sid").asString()).isEqualTo("AP123");
        assertThat(payload.path("exp").asLong()).isGreaterThan(Instant.now().getEpochSecond());
        // Signature check with the API key secret.
        String expected = TwilioCrypto.voiceToken(json, new TwilioSettings("AC123", "SK123", "api-key-secret", AUTH_TOKEN, "AP123",
                "+3615550000", java.time.Duration.ofHours(1), BASE), token.identity(),
                Instant.ofEpochSecond(payload.path("iat").asLong()), Instant.ofEpochSecond(payload.path("exp").asLong()));
        assertThat(token.token()).isEqualTo(expected);
        assertThat(cloud.status(access).available()).isTrue();
        assertThat(cloud.status(fixtures.addMember(access, WorkspaceRole.VIEWER)).available()).isFalse();
    }

    @Test
    void voiceWebhookDialsOnlyTheRecordedNumberOnceForItsOwner() throws Exception {
        WorkspaceAccess access = fixtures.newWorkspace();
        String phone = Fixtures.nextPhone();
        CallView call = cloudCall(access, phone);

        webhook("voice", voiceParams(call, access.userId(), "CA1" + UUID.randomUUID()), false, 403);

        WorkspaceAccess other = fixtures.addMember(access, WorkspaceRole.SALES_REP);
        assertThat(webhook("voice", voiceParams(call, other.userId(), "CA2" + UUID.randomUUID()), true, 200)).contains("<Reject");

        String twiml = webhook("voice", voiceParams(call, access.userId(), "CA3" + UUID.randomUUID()), true, 200);
        assertThat(twiml).contains("<Dial callerId=\"+3615550000\"").contains(">" + phone.replace(" ", "") + "</Number>")
                .contains("statusCallback=\"" + BASE + "/api/v1/public/webhooks/twilio/status?callId=" + call.id() + "\"")
                .doesNotContain("+15550001111");
        assertThat(webhook("voice", voiceParams(call, access.userId(), "CA4" + UUID.randomUUID()), true, 200)).contains("<Reject");

        CallView nativeCall = calling.startCall(access, new StartCall(fixtures.lead(access, "Natív Kft.", Fixtures.nextPhone()),
                null, null, null, CallMode.NATIVE));
        assertThat(webhook("voice", voiceParams(nativeCall, access.userId(), "CA5" + UUID.randomUUID()), true, 200)).contains("<Reject");
    }

    @Test
    void statusCallbacksRecordTheRealDurationAndKeepFinalStatuses() throws Exception {
        WorkspaceAccess access = fixtures.newWorkspace();
        CallView call = cloudCall(access, Fixtures.nextPhone());
        webhook("voice", voiceParams(call, access.userId(), "CA" + UUID.randomUUID()), true, 200);
        String path = "status?callId=" + call.id();

        webhook(path, Map.of("CallSid", "CAchild", "CallStatus", "completed", "CallDuration", "42"), true, 204);
        webhook(path, Map.of("CallSid", "CAchild", "CallStatus", "ringing"), true, 204);
        webhook(path, Map.of("CallSid", "CAchild", "CallStatus", "completed", "CallDuration", "42"), false, 403);
        assertThat(jdbc.sql("select provider_status from calls where id = ?").param(call.id()).query(String.class).single())
                .isEqualTo("completed");

        UUID outcome = outcomes.list(access).getFirst().id();
        CallView done = calling.completeCall(access, call.id(), new CompleteCall(outcome, null, 300, null));
        assertThat(done.durationSeconds()).isEqualTo(42);
    }

    @Test
    void cloudCallsNeedTheFeature() {
        WorkspaceAccess access = fixtures.newWorkspace();
        jdbc.sql("insert into workspace_features (workspace_id, key, enabled, updated_at) values (?, 'CLOUD_CALLING', false, now())")
                .param(access.workspaceId()).update();
        assertThatThrownBy(() -> cloudCall(access, Fixtures.nextPhone())).isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> cloud.token(access)).isInstanceOf(ForbiddenException.class);
        assertThat(cloud.status(access).available()).isFalse();
    }
}
