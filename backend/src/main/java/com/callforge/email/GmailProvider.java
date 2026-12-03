package com.callforge.email;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.util.UriComponentsBuilder;
import tools.jackson.databind.JsonNode;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;

/** Gmail through the Gmail API with OAuth 2.0 (scopes: send and read-only). */
@Component
class GmailProvider implements MailProvider {

    private static final String AUTH = "https://accounts.google.com/o/oauth2/v2/auth";
    private static final String TOKEN = "https://oauth2.googleapis.com/token";
    private static final String API = "https://gmail.googleapis.com/gmail/v1/users/me";
    private static final String SCOPES = "https://www.googleapis.com/auth/gmail.send https://www.googleapis.com/auth/gmail.readonly";

    private final String clientId;
    private final String clientSecret;
    private final RestClient http = RestClient.create();

    GmailProvider(@Value("${callforge.email.google.client-id:}") String clientId,
                  @Value("${callforge.email.google.client-secret:}") String clientSecret) {
        this.clientId = clientId;
        this.clientSecret = clientSecret;
    }

    @Override
    public Type type() {
        return Type.GMAIL;
    }

    @Override
    public boolean configured() {
        return !clientId.isBlank() && !clientSecret.isBlank();
    }

    @Override
    public String authorizationUrl(String state, String redirectUri) {
        return UriComponentsBuilder.fromUriString(AUTH).queryParam("client_id", clientId).queryParam("redirect_uri", redirectUri)
                .queryParam("response_type", "code").queryParam("scope", SCOPES).queryParam("access_type", "offline")
                .queryParam("prompt", "consent").queryParam("state", state).encode().build().toUriString();
    }

    @Override
    public Tokens exchange(String code, String redirectUri) {
        return OAuthClient.token(http, TOKEN, OAuthClient.form("grant_type", "authorization_code", "code", code,
                "redirect_uri", redirectUri, "client_id", clientId, "client_secret", clientSecret));
    }

    @Override
    public Tokens refresh(String refreshToken) {
        Tokens t = OAuthClient.token(http, TOKEN, OAuthClient.form("grant_type", "refresh_token", "refresh_token", refreshToken,
                "client_id", clientId, "client_secret", clientSecret));
        return t.refreshToken() == null ? new Tokens(t.accessToken(), refreshToken, t.expiresAt()) : t;
    }

    @Override
    public String address(String accessToken) {
        JsonNode profile = get(accessToken, API + "/profile");
        return profile.get("emailAddress").asString();
    }

    @Override
    public Sent send(String accessToken, OutgoingMail mail) {
        String raw = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(MimeMessages.build(mail).getBytes(StandardCharsets.UTF_8));
        Map<String, String> body = mail.threadId() == null ? Map.of("raw", raw) : Map.of("raw", raw, "threadId", mail.threadId());
        try {
            JsonNode sent = http.post().uri(API + "/messages/send").headers(h -> h.setBearerAuth(accessToken))
                    .contentType(MediaType.APPLICATION_JSON).body(body).retrieve().body(JsonNode.class);
            if (sent == null) throw new MailException("Gmail returned no message");
            return new Sent(sent.get("id").asString(), sent.hasNonNull("threadId") ? sent.get("threadId").asString() : null);
        } catch (RestClientResponseException e) {
            throw new MailException("Gmail refused the message (HTTP " + e.getStatusCode().value() + ")", e);
        }
    }

    @Override
    public List<Inbound> replies(String accessToken, String threadId, String ownAddress) {
        JsonNode thread = get(accessToken, API + "/threads/" + threadId
                + "?format=metadata&metadataHeaders=From&metadataHeaders=Subject");
        List<Inbound> result = new ArrayList<>();
        for (JsonNode m : thread.path("messages")) {
            String from = "";
            String subject = "";
            for (JsonNode h : m.path("payload").path("headers")) {
                if ("From".equalsIgnoreCase(h.path("name").asString())) from = h.path("value").asString();
                if ("Subject".equalsIgnoreCase(h.path("name").asString())) subject = h.path("value").asString();
            }
            if (from.toLowerCase().contains(ownAddress.toLowerCase())) continue;
            result.add(new Inbound(m.get("id").asString(), from, subject, m.path("snippet").asString(""),
                    Instant.ofEpochMilli(m.path("internalDate").asLong(System.currentTimeMillis()))));
        }
        return result;
    }

    private JsonNode get(String accessToken, String url) {
        try {
            JsonNode node = http.get().uri(url).headers(h -> h.setBearerAuth(accessToken)).retrieve().body(JsonNode.class);
            if (node == null) throw new MailException("Gmail returned an empty response");
            return node;
        } catch (RestClientResponseException e) {
            throw new MailException("Gmail request failed (HTTP " + e.getStatusCode().value() + ")", e);
        }
    }
}
