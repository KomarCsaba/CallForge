package com.callforge.identity;

import com.callforge.shared.AuditEvent;
import com.callforge.shared.BadRequestException;
import com.callforge.shared.ConflictException;
import com.callforge.shared.Ids;
import org.jspecify.annotations.Nullable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.UUID;

/** TOTP enrolment, verification and single-use recovery codes. */
@Service
@Transactional
class TwoFactor {

    static final int RECOVERY_CODE_COUNT = 10;
    private static final String CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"; // no 0/O, 1/I
    private static final SecureRandom RANDOM = new SecureRandom();

    private final UserRepository users;
    private final SecretCipher cipher;
    private final JdbcClient jdbc;
    private final PasswordEncoder passwordEncoder;
    private final ApplicationEventPublisher events;

    TwoFactor(UserRepository users, SecretCipher cipher, JdbcClient jdbc, PasswordEncoder passwordEncoder,
              ApplicationEventPublisher events) {
        this.users = users;
        this.cipher = cipher;
        this.jdbc = jdbc;
        this.passwordEncoder = passwordEncoder;
        this.events = events;
    }

    record Status(boolean enabled, int recoveryCodesRemaining) {
    }

    record TotpSetup(String secret, String otpauthUri) {
    }

    @Transactional(readOnly = true)
    Status status(UUID userId) {
        User user = users.findById(userId).orElseThrow();
        return new Status(user.isTotpEnabled(), user.isTotpEnabled() ? remainingCodes(userId) : 0);
    }

    @Transactional(readOnly = true)
    boolean isEnabled(UUID userId) {
        return users.findById(userId).map(User::isTotpEnabled).orElse(false);
    }

    TotpSetup beginSetup(UUID userId) {
        User user = users.findById(userId).orElseThrow();
        if (user.isTotpEnabled()) throw new ConflictException("Two-factor authentication is already enabled");
        String secret = Totp.newSecret();
        user.beginTotpEnrolment(cipher.encrypt(secret));
        return new TotpSetup(secret, Totp.otpauthUri("CallForge", user.getEmail(), secret));
    }

    /** Confirms enrolment with a first code from the app and returns fresh recovery codes. */
    List<String> enable(UUID userId, String code) {
        User user = users.findById(userId).orElseThrow();
        if (user.isTotpEnabled()) throw new ConflictException("Two-factor authentication is already enabled");
        if (user.getTotpPendingSecret() == null) throw new BadRequestException("Start the setup first");
        OptionalLong step = Totp.verify(cipher.decrypt(user.getTotpPendingSecret()), code, Instant.now(), Long.MIN_VALUE);
        if (step.isEmpty()) throw new BadRequestException("The code is not valid. Check the time on your phone and try again.");
        user.enableTotp(step.getAsLong());
        events.publishEvent(AuditEvent.account(userId, "auth.2fa_enabled", Map.of()));
        return replaceRecoveryCodes(userId);
    }

    void disable(UUID userId, String password, String code) {
        User user = users.findById(userId).orElseThrow();
        if (!user.isTotpEnabled()) return;
        if (!passwordEncoder.matches(password, user.getPasswordHash()) || !verify(user, code, code)) {
            throw new BadRequestException("Password or code is not valid");
        }
        user.disableTotp();
        jdbc.sql("delete from user_recovery_codes where user_id = ?").param(userId).update();
        events.publishEvent(AuditEvent.account(userId, "auth.2fa_disabled", Map.of()));
    }

    List<String> regenerateRecoveryCodes(UUID userId, String code) {
        User user = users.findById(userId).orElseThrow();
        if (!user.isTotpEnabled()) throw new ConflictException("Two-factor authentication is not enabled");
        if (!verify(user, code, null)) throw new BadRequestException("The code is not valid");
        events.publishEvent(AuditEvent.account(userId, "auth.recovery_codes_regenerated", Map.of()));
        return replaceRecoveryCodes(userId);
    }

    /** Second login step: a current TOTP code or an unused recovery code. */
    boolean verifyLogin(UUID userId, @Nullable String code, @Nullable String recoveryCode) {
        User user = users.findById(userId).orElseThrow();
        return user.isTotpEnabled() && verify(user, code, recoveryCode);
    }

    private boolean verify(User user, @Nullable String code, @Nullable String recoveryCode) {
        if (code != null && !code.isBlank()) {
            OptionalLong step = Totp.verify(cipher.decrypt(user.getTotpSecret()), code, Instant.now(), user.getTotpLastStep());
            if (step.isPresent()) {
                user.acceptTotpStep(step.getAsLong());
                return true;
            }
        }
        if (recoveryCode != null && !recoveryCode.isBlank()) {
            int used = jdbc.sql("""
                            update user_recovery_codes set used_at = ?
                            where id = (select id from user_recovery_codes
                                        where user_id = ? and code_hash = ? and used_at is null limit 1)""")
                    .param(OffsetDateTime.now(ZoneOffset.UTC)).param(user.getId()).param(hash(recoveryCode)).update();
            if (used == 1) {
                events.publishEvent(AuditEvent.account(user.getId(), "auth.recovery_code_used",
                        Map.of("remaining", remainingCodes(user.getId()))));
                return true;
            }
        }
        return false;
    }

    private int remainingCodes(UUID userId) {
        return jdbc.sql("select count(*) from user_recovery_codes where user_id = ? and used_at is null")
                .param(userId).query(Integer.class).single();
    }

    private List<String> replaceRecoveryCodes(UUID userId) {
        jdbc.sql("delete from user_recovery_codes where user_id = ?").param(userId).update();
        List<String> codes = new ArrayList<>();
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        for (int i = 0; i < RECOVERY_CODE_COUNT; i++) {
            StringBuilder sb = new StringBuilder();
            for (int j = 0; j < 10; j++) {
                if (j == 5) sb.append('-');
                sb.append(CODE_ALPHABET.charAt(RANDOM.nextInt(CODE_ALPHABET.length())));
            }
            String code = sb.toString();
            codes.add(code);
            jdbc.sql("insert into user_recovery_codes (id, user_id, code_hash, created_at) values (?, ?, ?, ?)")
                    .param(Ids.newId()).param(userId).param(hash(code)).param(now).update();
        }
        return codes;
    }

    static String hash(String recoveryCode) {
        String normalized = recoveryCode.replaceAll("[\\s-]", "").toUpperCase();
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(normalized.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
