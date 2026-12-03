package com.callforge.identity;

import com.callforge.shared.TooManyRequestsException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Locale;

/**
 * Locks an e-mail address for a while after repeated failed logins. Keyed by the address, not
 * the account, so unknown and known addresses behave the same (no account enumeration).
 * Shared through the database, so it holds across backend instances.
 */
@Component
class LoginThrottle {

    private final JdbcClient jdbc;
    private final int maxFailures;
    private final Duration window;
    private final Duration lockDuration;

    LoginThrottle(JdbcClient jdbc,
                  @Value("${callforge.security.login.max-failures:5}") int maxFailures,
                  @Value("${callforge.security.login.window:15m}") Duration window,
                  @Value("${callforge.security.login.lock-duration:15m}") Duration lockDuration) {
        this.jdbc = jdbc;
        this.maxFailures = maxFailures;
        this.window = window;
        this.lockDuration = lockDuration;
    }

    static String key(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }

    @Transactional(readOnly = true)
    public void checkNotLocked(String email) {
        jdbc.sql("select locked_until from login_throttle where login_key = ?").param(key(email))
                .query(OffsetDateTime.class).optional()
                .map(OffsetDateTime::toInstant)
                .filter(until -> until.isAfter(Instant.now()))
                .ifPresent(until -> {
                    throw new TooManyRequestsException("account-locked",
                            "Too many failed sign-in attempts. Try again later.", Duration.between(Instant.now(), until));
                });
    }

    /** Records a failure; returns true when this failure locked the address. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean recordFailure(String email) {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        int failures = jdbc.sql("""
                        insert into login_throttle (login_key, failures, first_failure_at) values (:k, 1, :now)
                        on conflict (login_key) do update set
                          failures = case when login_throttle.first_failure_at < :windowStart
                                            or login_throttle.locked_until < :now then 1 else login_throttle.failures + 1 end,
                          first_failure_at = case when login_throttle.first_failure_at < :windowStart
                                            or login_throttle.locked_until < :now then :now else login_throttle.first_failure_at end,
                          locked_until = case when login_throttle.locked_until < :now then null else login_throttle.locked_until end
                        returning failures""")
                .param("k", key(email)).param("now", now).param("windowStart", now.minus(window))
                .query(Integer.class).single();
        if (failures >= maxFailures) {
            jdbc.sql("update login_throttle set locked_until = ? where login_key = ?")
                    .param(now.plus(lockDuration)).param(key(email)).update();
            return failures == maxFailures;
        }
        return false;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void reset(String email) {
        jdbc.sql("delete from login_throttle where login_key = ?").param(key(email)).update();
    }
}
