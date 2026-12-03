package com.callforge.calling;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;

/** Adds business days (Monday–Friday) in the workspace's time zone, keeping the local time of day. */
final class BusinessDays {

    private BusinessDays() {
    }

    static Instant add(Instant from, int businessDays, ZoneId zone) {
        ZonedDateTime t = from.atZone(zone);
        int added = 0;
        while (added < businessDays) {
            t = t.plusDays(1);
            if (t.getDayOfWeek() != DayOfWeek.SATURDAY && t.getDayOfWeek() != DayOfWeek.SUNDAY) added++;
        }
        while (t.getDayOfWeek() == DayOfWeek.SATURDAY || t.getDayOfWeek() == DayOfWeek.SUNDAY) {
            t = t.plusDays(1);
        }
        return t.toInstant();
    }
}
