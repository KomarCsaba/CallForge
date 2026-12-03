package com.callforge.discovery;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Google Places API (New), Text Search. Results are used to start a conversation with a business,
 * within Google's terms: searches are explicit, capped per workspace and day, and logged.
 */
@Component
class GooglePlacesDirectory implements BusinessDirectory {

    private static final String URL = "https://places.googleapis.com/v1/places:searchText";
    private static final String FIELDS = "places.id,places.displayName,places.formattedAddress,places.addressComponents,"
            + "places.nationalPhoneNumber,places.internationalPhoneNumber,places.websiteUri,places.primaryTypeDisplayName,"
            + "places.businessStatus";

    private final String apiKey;
    private final RestClient http = RestClient.create();

    GooglePlacesDirectory(@Value("${callforge.discovery.google-places-api-key:}") String apiKey) {
        this.apiKey = apiKey;
    }

    @Override
    public String id() {
        return "GOOGLE_PLACES";
    }

    @Override
    public boolean configured() {
        return !apiKey.isBlank();
    }

    @Override
    public List<Listing> search(Criteria c) {
        String query = String.join(" ", java.util.stream.Stream.of(c.keywords(), c.industry(), c.city())
                .filter(s -> s != null && !s.isBlank()).toList());
        Map<String, Object> body = Map.of("textQuery", query, "regionCode", c.country(), "pageSize", Math.min(c.limit(), 20),
                "languageCode", "HU".equals(c.country()) ? "hu" : "en");
        JsonNode response;
        try {
            response = http.post().uri(URL).header("X-Goog-Api-Key", apiKey).header("X-Goog-FieldMask", FIELDS)
                    .contentType(MediaType.APPLICATION_JSON).body(body).retrieve().body(JsonNode.class);
        } catch (RestClientResponseException e) {
            throw new DirectoryException("Google Places refused the search (HTTP " + e.getStatusCode().value() + ")");
        }
        List<Listing> result = new ArrayList<>();
        if (response == null) return result;
        for (JsonNode p : response.path("places")) {
            if ("CLOSED_PERMANENTLY".equals(p.path("businessStatus").asString(""))) continue;
            String city = null;
            String country = null;
            for (JsonNode comp : p.path("addressComponents")) {
                for (JsonNode type : comp.path("types")) {
                    if ("locality".equals(type.asString())) city = comp.path("longText").asString(null);
                    if ("country".equals(type.asString())) country = comp.path("shortText").asString(null);
                }
            }
            String phone = p.hasNonNull("internationalPhoneNumber") ? p.get("internationalPhoneNumber").asString()
                    : p.path("nationalPhoneNumber").asString(null);
            result.add(new Listing(p.path("id").asString(), p.path("displayName").path("text").asString(""),
                    p.path("primaryTypeDisplayName").path("text").asString(null), p.path("formattedAddress").asString(null),
                    city, country, phone, p.path("websiteUri").asString(null)));
        }
        return result;
    }
}
