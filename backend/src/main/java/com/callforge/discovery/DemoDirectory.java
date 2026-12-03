package com.callforge.discovery;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Invented businesses for development and tests ({@code callforge.discovery.demo=true}), so the flow can
 * be tried without an API key. Never enable it in production.
 */
@Component
class DemoDirectory implements BusinessDirectory {

    private final boolean enabled;

    DemoDirectory(@Value("${callforge.discovery.demo:false}") boolean enabled) {
        this.enabled = enabled;
    }

    @Override
    public String id() {
        return "DEMO";
    }

    @Override
    public boolean configured() {
        return enabled;
    }

    @Override
    public List<Listing> search(Criteria c) {
        String what = c.industry() != null && !c.industry().isBlank() ? c.industry()
                : c.keywords() != null && !c.keywords().isBlank() ? c.keywords() : "Business";
        String city = c.city() == null || c.city().isBlank() ? "Budapest" : c.city();
        String label = Character.toUpperCase(what.charAt(0)) + what.substring(1).toLowerCase(Locale.ROOT);
        List<Listing> result = new ArrayList<>();
        for (int i = 1; i <= Math.min(c.limit(), 8); i++) {
            String slug = (what + "-" + city + "-" + i).toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-");
            result.add(new Listing("demo:" + slug, label + " " + city + " " + i + " Kft.", label, (10 + i) + " Demo utca, " + city,
                    city, c.country(), String.format("+3612%07d", Math.abs(slug.hashCode()) % 10_000_000),
                    i % 3 == 0 ? null : "https://" + slug + ".example.test"));
        }
        return result;
    }
}
