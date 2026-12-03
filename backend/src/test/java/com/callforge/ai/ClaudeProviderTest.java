package com.callforge.ai;

import com.callforge.ai.AiModel.EmailDraft;
import com.callforge.ai.AiProvider.AiException;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The Claude provider against a fake Messages API: request shape, structured answer and refusal handling. */
class ClaudeProviderTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private HttpServer server;
    private final AtomicReference<String> response = new AtomicReference<>();
    private final AtomicReference<JsonNode> lastBody = new AtomicReference<>();
    private final AtomicReference<String> lastBeta = new AtomicReference<>();
    private final AtomicReference<String> lastKey = new AtomicReference<>();

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/v1/messages", exchange -> {
            lastBody.set(JSON.readTree(exchange.getRequestBody().readAllBytes()));
            lastBeta.set(exchange.getRequestHeaders().getFirst("anthropic-beta"));
            String auth = exchange.getRequestHeaders().getFirst("Authorization");
            lastKey.set(auth != null ? auth : exchange.getRequestHeaders().getFirst("X-Api-Key"));
            byte[] body = response.get().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private ClaudeProvider provider(String key) {
        return new ClaudeProvider(key, "http://127.0.0.1:" + server.getAddress().getPort(), "claude-opus-5-5", 16000, "medium", true);
    }

    private static String message(String stopReason, String text) {
        return """
                {"id":"msg_1","type":"message","role":"assistant","model":"claude-opus-5-5",
                 "content":[{"type":"text","text":%s}],
                 "stop_reason":"%s","stop_sequence":null,"usage":{"input_tokens":321,"output_tokens":54}}"""
                .formatted(JSON.writeValueAsString(text), stopReason);
    }

    @Test
    void sendsStructuredRequestWithRefusalFallbacksAndParsesTheAnswer() {
        response.set(message("end_turn", "{\"subject\":\"Hello\",\"body\":\"Thanks for the call.\"}"));

        var result = provider("test-key").generate("system prompt", "user prompt", EmailDraft.class);

        assertThat(result.value()).isEqualTo(new EmailDraft("Hello", "Thanks for the call."));
        assertThat(result.inputTokens()).isEqualTo(321);
        assertThat(result.outputTokens()).isEqualTo(54);
        JsonNode body = lastBody.get();
        assertThat(body.get("model").asString()).isEqualTo("claude-opus-5-5");
        assertThat(body.get("max_tokens").asInt()).isEqualTo(16000);
        assertThat(body.get("fallbacks").asString()).isEqualTo("default");
        assertThat(body.has("thinking")).isFalse();
        assertThat(body.get("output_config").get("effort").asString()).isEqualTo("medium");
        assertThat(body.get("output_config").get("format").get("type").asString()).isEqualTo("json_schema");
        assertThat(body.get("output_config").get("format").get("schema").get("properties").has("subject")).isTrue();
        assertThat(body.toString()).contains("system prompt", "user prompt");
        assertThat(lastBeta.get()).contains(ClaudeProvider.FALLBACK_BETA);
        assertThat(lastKey.get()).endsWith("test-key");
    }

    @Test
    void refusalsAndTruncationBecomeErrors() {
        response.set(message("refusal", ""));
        assertThatThrownBy(() -> provider("k").generate("s", "u", EmailDraft.class))
                .isInstanceOfSatisfying(AiException.class, e -> assertThat(e.code()).isEqualTo("ai-declined"));

        response.set(message("max_tokens", "{\"subject\":\"Hel"));
        assertThatThrownBy(() -> provider("k").generate("s", "u", EmailDraft.class))
                .isInstanceOfSatisfying(AiException.class, e -> assertThat(e.code()).isEqualTo("ai-unavailable"));
    }

    @Test
    void withoutKeyItIsNotConfigured() {
        ClaudeProvider provider = provider("");
        assertThat(provider.configured()).isFalse();
        assertThatThrownBy(() -> provider.generate("s", "u", EmailDraft.class)).isInstanceOf(AiException.class);
    }
}
