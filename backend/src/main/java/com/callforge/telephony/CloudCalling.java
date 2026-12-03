package com.callforge.telephony;

import com.callforge.calling.CallMode;
import com.callforge.calling.CallingEngine;
import com.callforge.calling.CallingEngine.ProviderCall;
import com.callforge.lead.Leads;
import com.callforge.platform.Feature;
import com.callforge.platform.FeatureFlags;
import com.callforge.shared.ConflictException;
import com.callforge.workspace.Permission;
import com.callforge.workspace.WorkspaceAccess;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.util.HtmlUtils;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/** Public API of the cloud calling module. */
@Service
public class CloudCalling {

    private static final Logger log = LoggerFactory.getLogger(CloudCalling.class);
    /** A browser must place the call soon after CallForge recorded it. */
    static final Duration DIAL_WINDOW = Duration.ofMinutes(10);

    public record CloudStatus(boolean available, @Nullable String callerId) {
    }

    public record VoiceToken(String token, String identity, Instant expiresAt) {
    }

    private final TwilioSettings settings;
    private final FeatureFlags features;
    private final CallingEngine calling;
    private final Leads leads;
    private final JsonMapper json;

    CloudCalling(TwilioSettings settings, FeatureFlags features, CallingEngine calling, Leads leads, JsonMapper json) {
        this.settings = settings;
        this.features = features;
        this.calling = calling;
        this.leads = leads;
        this.json = json;
    }

    public CloudStatus status(WorkspaceAccess access) {
        boolean available = settings.enabled() && access.can(Permission.MAKE_CALLS)
                && features.isEnabled(access.workspaceId(), Feature.CLOUD_CALLING);
        return new CloudStatus(available, available ? settings.callerId : null);
    }

    public VoiceToken token(WorkspaceAccess access) {
        access.require(Permission.MAKE_CALLS);
        if (!settings.enabled()) throw new ConflictException("Cloud calling is not configured on this server");
        features.require(access.workspaceId(), Feature.CLOUD_CALLING);
        Instant now = Instant.now();
        Instant expires = now.plus(settings.tokenTtl);
        String identity = identity(access.userId());
        return new VoiceToken(TwilioCrypto.voiceToken(json, settings, identity, now, expires), identity, expires);
    }

    static String identity(UUID userId) {
        return "u" + userId.toString().replace("-", "");
    }

    /**
     * TwiML for Twilio's request to connect a browser call. Only the number of the named CallForge call is
     * dialled, only for the user who started it, only once, and never to a suppressed number.
     */
    String voiceTwiml(@Nullable String callIdParam, @Nullable String from, @Nullable String callSid) {
        Optional<ProviderCall> found = parse(callIdParam).flatMap(calling::providerCall);
        String refusal = found.isEmpty() ? "unknown call" : refusal(found.get(), from);
        if (refusal == null && (callSid == null || !calling.attachProviderCall(found.get().id(), callSid))) refusal = "already dialled";
        if (refusal != null) {
            log.info("Refused cloud call {}: {}", callIdParam, refusal);
            return "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Response><Reject reason=\"rejected\"/></Response>";
        }
        ProviderCall call = found.get();
        String status = settings.webhookUrl("status") + "?callId=" + call.id();
        return """
                <?xml version="1.0" encoding="UTF-8"?><Response>\
                <Dial callerId="%s" answerOnBridge="true" timeout="30">\
                <Number statusCallback="%s" statusCallbackMethod="POST" statusCallbackEvent="initiated ringing answered completed">%s</Number>\
                </Dial></Response>""".formatted(HtmlUtils.htmlEscape(settings.callerId), HtmlUtils.htmlEscape(status),
                HtmlUtils.htmlEscape(call.phone()));
    }

    private @Nullable String refusal(ProviderCall c, @Nullable String from) {
        if (c.mode() != CallMode.CLOUD) return "not a cloud call";
        if (!("client:" + identity(c.userId())).equals(from)) return "placed by another user";
        if (c.completed()) return "already completed";
        if (c.providerCallSid() != null) return "already dialled";
        if (c.startedAt().isBefore(Instant.now().minus(DIAL_WINDOW))) return "too old";
        if (c.phone() == null || !c.phone().matches("\\+[1-9]\\d{6,14}")) return "no valid number";
        if (leads.isSuppressed(c.workspaceId(), c.phone())) return "do not call";
        if (!features.isEnabled(c.workspaceId(), Feature.CLOUD_CALLING)) return "feature disabled";
        return null;
    }

    void statusCallback(@Nullable String callIdParam, @Nullable String status, @Nullable String duration) {
        Optional<UUID> id = parse(callIdParam);
        if (id.isEmpty() || status == null || status.isBlank()) return;
        Integer seconds = null;
        if (duration != null) {
            try {
                seconds = Math.max(0, Integer.parseInt(duration.trim()));
            } catch (NumberFormatException ignored) {
                // leave the duration unknown
            }
        }
        calling.recordProviderStatus(id.get(), status.length() > 20 ? status.substring(0, 20) : status, seconds);
    }

    private static Optional<UUID> parse(@Nullable String id) {
        if (id == null) return Optional.empty();
        try {
            return Optional.of(UUID.fromString(id.trim()));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }
}
