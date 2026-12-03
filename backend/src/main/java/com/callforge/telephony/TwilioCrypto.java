package com.callforge.telephony;

import org.jspecify.annotations.Nullable;
import tools.jackson.databind.json.JsonMapper;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;

/** Twilio access tokens (JWT, HS256) and webhook signatures (HMAC-SHA1). */
final class TwilioCrypto {

    private TwilioCrypto() {
    }

    /** A Voice access token that may place outgoing calls through the TwiML app and receive none. */
    static String voiceToken(JsonMapper json, TwilioSettings s, String identity, Instant now, Instant expires) {
        Map<String, Object> header = new LinkedHashMap<>();
        header.put("typ", "JWT");
        header.put("alg", "HS256");
        header.put("cty", "twilio-fpa;v=1");
        Map<String, Object> grants = new LinkedHashMap<>();
        grants.put("identity", identity);
        grants.put("voice", Map.of("outgoing", Map.of("application_sid", s.twimlAppSid), "incoming", Map.of("allow", false)));
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("jti", s.apiKeySid + "-" + now.getEpochSecond());
        payload.put("iss", s.apiKeySid);
        payload.put("sub", s.accountSid);
        payload.put("iat", now.getEpochSecond());
        payload.put("nbf", now.getEpochSecond());
        payload.put("exp", expires.getEpochSecond());
        payload.put("grants", grants);
        Base64.Encoder b64 = Base64.getUrlEncoder().withoutPadding();
        String signingInput = b64.encodeToString(json.writeValueAsBytes(header)) + "." + b64.encodeToString(json.writeValueAsBytes(payload));
        return signingInput + "." + b64.encodeToString(hmac("HmacSHA256", s.apiKeySecret, signingInput));
    }

    /** Twilio signs the full URL followed by the POST parameters sorted by name (name then value, no separators). */
    static String signature(String authToken, String url, Map<String, String> params) {
        StringBuilder data = new StringBuilder(url);
        new TreeMap<>(params).forEach((k, v) -> data.append(k).append(v));
        return Base64.getEncoder().encodeToString(hmac("HmacSHA1", authToken, data.toString()));
    }

    static boolean validSignature(String authToken, String url, Map<String, String> params, @Nullable String header) {
        if (header == null || header.isBlank() || authToken.isBlank()) return false;
        return MessageDigest.isEqual(signature(authToken, url, params).getBytes(StandardCharsets.US_ASCII),
                header.trim().getBytes(StandardCharsets.US_ASCII));
    }

    private static byte[] hmac(String algorithm, String key, String data) {
        try {
            Mac mac = Mac.getInstance(algorithm);
            mac.init(new SecretKeySpec(key.getBytes(StandardCharsets.UTF_8), algorithm));
            return mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }
}
