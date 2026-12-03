package com.callforge.calling;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;

import static org.assertj.core.api.Assertions.assertThat;

class BusinessDaysTest {

    private static final ZoneId BUDAPEST = ZoneId.of("Europe/Budapest");

    private static Instant at(String local) {
        return ZonedDateTime.of(java.time.LocalDateTime.parse(local), BUDAPEST).toInstant();
    }

    @Test
    void skipsWeekends() {
        // Thursday + 2 business days = Monday, same local time
        assertThat(BusinessDays.add(at("2026-12-03T10:15:00"), 2, BUDAPEST)).isEqualTo(at("2026-12-07T10:15:00"));
    }

    @Test
    void zeroDaysOnWeekendMovesToMonday() {
        assertThat(BusinessDays.add(at("2026-12-05T09:00:00"), 0, BUDAPEST)).isEqualTo(at("2026-12-07T09:00:00"));
    }

    @Test
    void keepsLocalTimeAcrossDstChange() {
        // Friday 2027-03-26 + 1 business day = Monday 2027-03-29, after the switch to summer time
        assertThat(BusinessDays.add(at("2027-03-26T09:00:00"), 1, BUDAPEST)).isEqualTo(at("2027-03-29T09:00:00"));
    }
}
