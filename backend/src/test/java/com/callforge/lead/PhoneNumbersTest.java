package com.callforge.lead;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

class PhoneNumbersTest {

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "06 30 123 4567   | HU | +36301234567",
            "+36 (1) 234-5678 | HU | +3612345678",
            "0036 20 111 2233 | HU | +36201112233",
            "(415) 555-2671   | US | +14155552671",
            "+44 20 7946 0958 | HU | +442079460958"})
    void normalizesToE164(String raw, String region, String expected) {
        assertThat(PhoneNumbers.toE164(raw, region)).contains(expected);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {"12 | HU", "not a number | HU", "' ' | HU"})
    void rejectsInvalidNumbers(String raw, String region) {
        assertThat(PhoneNumbers.toE164(raw, region)).isEmpty();
    }
}
