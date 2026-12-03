package com.callforge.ai;

import com.anthropic.client.AnthropicClient;
import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import com.anthropic.core.JsonValue;
import com.anthropic.errors.AnthropicException;
import com.anthropic.models.messages.MessageCreateParams;
import com.anthropic.models.messages.OutputConfig;
import com.anthropic.models.messages.StopReason;
import com.anthropic.models.messages.StructuredMessage;
import com.anthropic.models.messages.StructuredMessageCreateParams;
import com.anthropic.models.messages.StructuredOutputConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Locale;

/**
 * Claude through the official Java SDK, with structured outputs. Refusal fallbacks are on by default: a request
 * that the model's safety classifiers decline is re-run server-side on the model Anthropic recommends for that
 * category instead of failing ({@code fallbacks: "default"}). Without an API key the provider is not configured.
 */
@Component
@ConditionalOnProperty(name = "callforge.ai.dev", havingValue = "false", matchIfMissing = true)
class ClaudeProvider implements AiProvider {

    private static final Logger log = LoggerFactory.getLogger(ClaudeProvider.class);
    static final String FALLBACK_BETA = "server-side-fallback-2026-07-01";

    private final AnthropicClient client;
    private final String model;
    private final long maxTokens;
    private final OutputConfig.Effort effort;
    private final boolean fallbacks;

    ClaudeProvider(@Value("${callforge.ai.api-key:}") String apiKey,
                   @Value("${callforge.ai.base-url:}") String baseUrl,
                   @Value("${callforge.ai.model:claude-opus-5-5}") String model,
                   @Value("${callforge.ai.max-tokens:16000}") long maxTokens,
                   @Value("${callforge.ai.effort:medium}") String effort,
                   @Value("${callforge.ai.refusal-fallbacks:true}") boolean fallbacks) {
        if (apiKey.isBlank()) {
            this.client = null;
        } else {
            AnthropicOkHttpClient.Builder builder = AnthropicOkHttpClient.builder().apiKey(apiKey)
                    .timeout(Duration.ofSeconds(120)).maxRetries(2);
            if (!baseUrl.isBlank()) builder.baseUrl(baseUrl);
            this.client = builder.build();
        }
        this.model = model;
        this.maxTokens = maxTokens;
        this.effort = OutputConfig.Effort.of(effort.toLowerCase(Locale.ROOT));
        this.fallbacks = fallbacks;
    }

    @Override
    public boolean configured() {
        return client != null;
    }

    @Override
    public <T> Result<T> generate(String system, String user, Class<T> type) {
        if (client == null) {
            throw new AiException("ai-not-configured", "The AI assistant is not configured", null);
        }
        StructuredMessageCreateParams.Builder<T> params = MessageCreateParams.builder()
                .model(model)
                .maxTokens(maxTokens)
                .system(system)
                .addUserMessage(user)
                .outputConfig(StructuredOutputConfig.<T>builder().format(type).effort(effort).build());
        if (fallbacks) {
            params.putAdditionalHeader("anthropic-beta", FALLBACK_BETA)
                    .putAdditionalBodyProperty("fallbacks", JsonValue.from("default"));
        }
        StructuredMessage<T> message;
        T value;
        try {
            message = client.messages().create(params.build());
            StopReason stop = message.stopReason().orElse(null);
            if (StopReason.REFUSAL.equals(stop)) {
                throw new AiException("ai-declined", "The AI model declined this request", null);
            }
            if (StopReason.MAX_TOKENS.equals(stop)) {
                throw new AiException("ai-unavailable", "The answer was cut off", null);
            }
            value = message.content().stream()
                    .flatMap(block -> block.text().stream())
                    .map(text -> text.text())
                    .findFirst()
                    .orElseThrow(() -> new AiException("ai-unavailable", "The AI service returned no answer", null));
        } catch (AnthropicException e) {
            log.warn("Claude request failed: {}", e.getMessage());
            throw new AiException("ai-unavailable", "The AI service could not be reached", e);
        }
        return new Result<>(value, message.usage().inputTokens(), message.usage().outputTokens());
    }
}
