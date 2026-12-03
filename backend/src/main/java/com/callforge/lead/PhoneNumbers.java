package com.callforge.lead;

import com.google.i18n.phonenumbers.NumberParseException;
import com.google.i18n.phonenumbers.PhoneNumberUtil;
import com.google.i18n.phonenumbers.Phonenumber;

import java.util.Optional;

/** Normalizes user-entered phone numbers to E.164 using Google's libphonenumber. */
public final class PhoneNumbers {

    private static final PhoneNumberUtil UTIL = PhoneNumberUtil.getInstance();

    private PhoneNumbers() {
    }

    /**
     * @param raw    the number as typed or imported, e.g. "06 30 123 4567" or "+36301234567"
     * @param region default region (ISO 3166-1 alpha-2) for numbers without a country code
     * @return the E.164 form, or empty if the number is not valid
     */
    public static Optional<String> toE164(String raw, String region) {
        if (raw == null || raw.isBlank()) return Optional.empty();
        try {
            Phonenumber.PhoneNumber number = UTIL.parse(raw.trim(), region);
            if (!UTIL.isValidNumber(number)) return Optional.empty();
            return Optional.of(UTIL.format(number, PhoneNumberUtil.PhoneNumberFormat.E164));
        } catch (NumberParseException e) {
            return Optional.empty();
        }
    }

    /** Human-friendly international format for display, falling back to the input. */
    public static String format(String e164) {
        if (e164 == null) return null;
        try {
            return UTIL.format(UTIL.parse(e164, null), PhoneNumberUtil.PhoneNumberFormat.INTERNATIONAL);
        } catch (NumberParseException e) {
            return e164;
        }
    }
}
