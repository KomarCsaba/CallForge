package com.callforge.identity;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class TotpTest {

    // RFC 6238 appendix B, SHA-1 seed "12345678901234567890" (8-digit values, last 6 digits here).
    private static final String SECRET = Totp.Base32.encode("12345678901234567890".getBytes(StandardCharsets.US_ASCII));

    @Test
    void matchesRfc6238TestVectors() {
        byte[] key = Totp.Base32.decode(SECRET);
        assertThat(Totp.generate(key, 59 / 30)).isEqualTo("287082");
        assertThat(Totp.generate(key, 1111111109L / 30)).isEqualTo("081804");
        assertThat(Totp.generate(key, 2000000000L / 30)).isEqualTo("279037");
    }

    @Test
    void acceptsAdjacentStepsButNotReplays() {
        Instant now = Instant.ofEpochSecond(1111111109L);
        long step = now.getEpochSecond() / 30;
        String code = Totp.generate(Totp.Base32.decode(SECRET), step - 1);
        assertThat(Totp.verify(SECRET, code, now, Long.MIN_VALUE)).hasValue(step - 1);
        assertThat(Totp.verify(SECRET, code, now, step - 1)).isEmpty();
        assertThat(Totp.verify(SECRET, "12 34 56", now, Long.MIN_VALUE)).isEmpty();
        assertThat(Totp.verify(SECRET, "abc", now, Long.MIN_VALUE)).isEmpty();
    }

    @Test
    void base32RoundTrips() {
        byte[] data = {0, 1, 2, (byte) 250, 99, 17, 42};
        assertThat(Totp.Base32.decode(Totp.Base32.encode(data))).isEqualTo(data);
        assertThat(Totp.newSecret()).hasSize(32).matches("[A-Z2-7]+");
    }

    @Test
    void otpauthUriNamesIssuerAndAccount() {
        assertThat(Totp.otpauthUri("CallForge", "anna@example.com", "ABC"))
                .isEqualTo("otpauth://totp/CallForge:anna%40example.com?secret=ABC&issuer=CallForge&algorithm=SHA1&digits=6&period=30");
    }
}
