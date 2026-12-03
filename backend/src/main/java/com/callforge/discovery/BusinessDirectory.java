package com.callforge.discovery;

import org.jspecify.annotations.Nullable;

import java.util.List;

/** A source of business listings (e.g. Google Places). Implementations must respect the source's terms. */
interface BusinessDirectory {

    record Criteria(@Nullable String keywords, @Nullable String industry, @Nullable String city, String country, int limit) {
    }

    record Listing(String externalId, String name, @Nullable String category, @Nullable String address,
                   @Nullable String city, @Nullable String country, @Nullable String phone, @Nullable String website) {
    }

    /** Stable identifier stored with every search and result, e.g. {@code GOOGLE_PLACES}. */
    String id();

    boolean configured();

    List<Listing> search(Criteria criteria);
}
