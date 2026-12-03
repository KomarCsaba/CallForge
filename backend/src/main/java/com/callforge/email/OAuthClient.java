package com.callforge.email;

import com.callforge.email.MailProvider.Tokens;
import org.springframework.http.MediaType;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.databind.JsonNode;

import java.time.Instant;

/** The authorization-code and refresh-token grants, shared by the Google and Microsoft providers. */
final class OAuthClient {

    private OAuthClient() {
    }

    static Tokens token(RestClient http, String tokenUrl, MultiValueMap<String, String> form) {
        try {
            JsonNode body = http.post().uri(tokenUrl).contentType(MediaType.APPLICATION_FORM_URLENCODED).body(form)
                    .retrieve().body(JsonNode.class);
            if (body == null || !body.hasNonNull("access_token")) throw new MailException("The provider returned no access token");
            String refresh = body.hasNonNull("refresh_token") ? body.get("refresh_token").asString() : null;
            long expiresIn = body.hasNonNull("expires_in") ? body.get("expires_in").asLong() : 3600;
            return new Tokens(body.get("access_token").asString(), refresh, Instant.now().plusSeconds(expiresIn));
        } catch (RestClientResponseException e) {
            throw new MailException("Authorization with the mail provider failed (HTTP " + e.getStatusCode().value() + ")", e);
        }
    }

    static MultiValueMap<String, String> form(String... pairs) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        for (int i = 0; i < pairs.length; i += 2) form.add(pairs[i], pairs[i + 1]);
        return form;
    }
}
