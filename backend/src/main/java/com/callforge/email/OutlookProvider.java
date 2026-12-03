package com.callforge.email;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.util.UriComponentsBuilder;
import tools.jackson.databind.JsonNode;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Outlook / Microsoft 365 through Microsoft Graph with OAuth 2.0. */
@Component
class OutlookProvider implements MailProvider {

    private static final String LOGIN = "https://login.microsoftonline.com/common/oauth2/v2.0";
    private static final String GRAPH = "https://graph.microsoft.com/v1.0/me";
    private static final String SCOPES = "offline_access User.Read Mail.Send Mail.ReadWrite";

    private final String clientId;
    private final String clientSecret;
    private final RestClient http = RestClient.create();

    OutlookProvider(@Value("${callforge.email.microsoft.client-id:}") String clientId,
                    @Value("${callforge.email.microsoft.client-secret:}") String clientSecret) {
        this.clientId = clientId;
        this.clientSecret = clientSecret;
    }

    @Override
    public Type type() {
        return Type.OUTLOOK;
    }

    @Override
    public boolean configured() {
        return !clientId.isBlank() && !clientSecret.isBlank();
    }

    @Override
    public String authorizationUrl(String state, String redirectUri) {
        return UriComponentsBuilder.fromUriString(LOGIN + "/authorize").queryParam("client_id", clientId)
                .queryParam("redirect_uri", redirectUri).queryParam("response_type", "code").queryParam("response_mode", "query")
                .queryParam("scope", SCOPES).queryParam("state", state).encode().build().toUriString();
    }

    @Override
    public Tokens exchange(String code, String redirectUri) {
        return OAuthClient.token(http, LOGIN + "/token", OAuthClient.form("grant_type", "authorization_code", "code", code,
                "redirect_uri", redirectUri, "client_id", clientId, "client_secret", clientSecret, "scope", SCOPES));
    }

    @Override
    public Tokens refresh(String refreshToken) {
        return OAuthClient.token(http, LOGIN + "/token", OAuthClient.form("grant_type", "refresh_token",
                "refresh_token", refreshToken, "client_id", clientId, "client_secret", clientSecret, "scope", SCOPES));
    }

    @Override
    public String address(String accessToken) {
        JsonNode me = call(() -> http.get().uri(GRAPH + "?$select=mail,userPrincipalName").headers(h -> h.setBearerAuth(accessToken))
                .retrieve().body(JsonNode.class));
        return me.hasNonNull("mail") ? me.get("mail").asString() : me.get("userPrincipalName").asString();
    }

    @Override
    public Sent send(String accessToken, OutgoingMail mail) {
        // Create a draft first: unlike sendMail, it returns the message and conversation ids.
        Map<String, Object> message = Map.of(
                "subject", MimeMessages.header(mail.subject()),
                "body", Map.of("contentType", "Text", "content", mail.body()),
                "toRecipients", List.of(Map.of("emailAddress", Map.of("address", MimeMessages.header(mail.to())))));
        JsonNode draft = call(() -> http.post().uri(GRAPH + "/messages").headers(h -> h.setBearerAuth(accessToken))
                .contentType(MediaType.APPLICATION_JSON).body(message).retrieve().body(JsonNode.class));
        String id = draft.get("id").asString();
        call(() -> {
            http.post().uri(GRAPH + "/messages/{id}/send", id).headers(h -> h.setBearerAuth(accessToken)).retrieve().toBodilessEntity();
            return draft;
        });
        return new Sent(draft.hasNonNull("internetMessageId") ? draft.get("internetMessageId").asString() : id,
                draft.hasNonNull("conversationId") ? draft.get("conversationId").asString() : null);
    }

    @Override
    public List<Inbound> replies(String accessToken, String threadId, String ownAddress) {
        JsonNode page = call(() -> http.get().uri(UriComponentsBuilder.fromUriString(GRAPH + "/messages")
                        .queryParam("$filter", "conversationId eq '" + threadId.replace("'", "''") + "'")
                        .queryParam("$select", "id,from,subject,bodyPreview,receivedDateTime").encode().build().toUri())
                .headers(h -> h.setBearerAuth(accessToken)).retrieve().body(JsonNode.class));
        List<Inbound> result = new ArrayList<>();
        for (JsonNode m : page.path("value")) {
            String from = m.path("from").path("emailAddress").path("address").asString("");
            if (from.equalsIgnoreCase(ownAddress)) continue;
            result.add(new Inbound(m.get("id").asString(), from, m.path("subject").asString(""), m.path("bodyPreview").asString(""),
                    Instant.parse(m.path("receivedDateTime").asString(Instant.now().toString()))));
        }
        return result;
    }

    private static JsonNode call(java.util.function.Supplier<JsonNode> request) {
        try {
            JsonNode node = request.get();
            if (node == null) throw new MailException("Microsoft Graph returned an empty response");
            return node;
        } catch (RestClientResponseException e) {
            throw new MailException("Microsoft Graph request failed (HTTP " + e.getStatusCode().value() + ")", e);
        }
    }
}
