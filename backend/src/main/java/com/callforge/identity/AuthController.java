package com.callforge.identity;

import com.callforge.shared.UserPrincipal;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.callforge.shared.AuditEvent;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.Nullable;
import org.springframework.context.ApplicationEventPublisher;

import java.io.Serializable;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

@Tag(name = "Auth")
@RestController
@RequestMapping("/api/v1/auth")
class AuthController {

    private final AuthenticationManager authenticationManager;
    private final UserAccounts accounts;
    private final SessionLogin sessionLogin;
    private final LoginThrottle throttle;
    private final TwoFactor twoFactor;
    private final ApplicationEventPublisher events;

    AuthController(AuthenticationManager authenticationManager, UserAccounts accounts, SessionLogin sessionLogin,
                   LoginThrottle throttle, TwoFactor twoFactor, ApplicationEventPublisher events) {
        this.authenticationManager = authenticationManager;
        this.accounts = accounts;
        this.sessionLogin = sessionLogin;
        this.throttle = throttle;
        this.twoFactor = twoFactor;
        this.events = events;
    }

    record LoginRequest(@NotBlank @Email String email, @NotBlank String password) {
    }

    /** Issues the CSRF cookie; the SPA calls this once before its first mutating request. */
    @GetMapping("/csrf")
    Map<String, String> csrf(CsrfToken token) {
        return Map.of("headerName", token.getHeaderName(), "token", token.getToken());
    }

    record LoginResponse(@Nullable UserSummary user, boolean mfaRequired) {
    }

    record MfaRequest(@Nullable @Size(max = 12) String code, @Nullable @Size(max = 20) String recoveryCode) {
    }

    /** Pending second-factor state, kept in the (not yet authenticated) session. */
    record PendingMfa(UUID userId, String email, Instant expiresAt, int attempts) implements Serializable {
    }

    static final String PENDING_MFA = "callforge.pendingMfa";
    private static final Duration MFA_TIMEOUT = Duration.ofMinutes(5);
    private static final int MFA_MAX_ATTEMPTS = 5;

    @PostMapping("/login")
    LoginResponse login(@Valid @RequestBody LoginRequest body, HttpServletRequest request, HttpServletResponse response) {
        throttle.checkNotLocked(body.email());
        Authentication auth;
        try {
            auth = authenticationManager.authenticate(
                    UsernamePasswordAuthenticationToken.unauthenticated(body.email(), body.password()));
        } catch (AuthenticationException e) {
            boolean locked = throttle.recordFailure(body.email());
            UUID known = accounts.findByEmail(body.email()).map(UserSummary::id).orElse(null);
            events.publishEvent(AuditEvent.account(known, locked ? "auth.locked" : "auth.login_failed",
                    Map.of("email", LoginThrottle.key(body.email()))));
            throw new BadCredentialsException("Invalid e-mail or password");
        }
        throttle.reset(body.email());
        UserPrincipal principal = (UserPrincipal) auth.getPrincipal();
        UserSummary user = accounts.findById(principal.id()).orElseThrow();
        requireActive(user);
        if (twoFactor.isEnabled(user.id())) {
            request.getSession(true).setAttribute(PENDING_MFA,
                    new PendingMfa(user.id(), user.email(), Instant.now().plus(MFA_TIMEOUT), 0));
            return new LoginResponse(null, true);
        }
        sessionLogin.login(user, request, response);
        events.publishEvent(AuditEvent.account(user.id(), "auth.login", Map.of()));
        return new LoginResponse(user, false);
    }

    /** Second step of a login with two-factor authentication. */
    @PostMapping("/login/mfa")
    LoginResponse loginMfa(@Valid @RequestBody MfaRequest body, HttpServletRequest request, HttpServletResponse response) {
        HttpSession session = request.getSession(false);
        PendingMfa pending = session == null ? null : (PendingMfa) session.getAttribute(PENDING_MFA);
        if (pending == null || pending.expiresAt().isBefore(Instant.now())) {
            if (session != null) session.removeAttribute(PENDING_MFA);
            throw new BadCredentialsException("The sign-in has expired. Enter your password again.");
        }
        if (!twoFactor.verifyLogin(pending.userId(), body.code(), body.recoveryCode())) {
            int attempts = pending.attempts() + 1;
            if (attempts >= MFA_MAX_ATTEMPTS) {
                session.removeAttribute(PENDING_MFA);
                throttle.recordFailure(pending.email());
            } else {
                session.setAttribute(PENDING_MFA, new PendingMfa(pending.userId(), pending.email(), pending.expiresAt(), attempts));
            }
            events.publishEvent(AuditEvent.account(pending.userId(), "auth.mfa_failed", Map.of("attempt", attempts)));
            throw new BadCredentialsException("The code is not valid");
        }
        session.removeAttribute(PENDING_MFA);
        UserSummary user = accounts.findById(pending.userId()).orElseThrow();
        requireActive(user);
        sessionLogin.login(user, request, response);
        events.publishEvent(AuditEvent.account(user.id(), "auth.login", Map.of("mfa", true)));
        return new LoginResponse(user, false);
    }

    /** Checked only after the password, so the response does not reveal whether an account exists. */
    private void requireActive(UserSummary user) {
        if (accounts.isDisabled(user.id())) {
            events.publishEvent(AuditEvent.account(user.id(), "auth.login_disabled", Map.of()));
            throw new com.callforge.shared.ForbiddenException("account-disabled",
                    "This account has been disabled. Contact support for details.");
        }
    }

    @PostMapping("/logout")
    ResponseEntity<Void> logout(HttpServletRequest request, HttpServletResponse response, Authentication auth) {
        if (auth != null && auth.getPrincipal() instanceof UserPrincipal p) {
            events.publishEvent(AuditEvent.account(p.id(), "auth.logout", Map.of()));
        }
        new SecurityContextLogoutHandler().logout(request, response, auth);
        return ResponseEntity.noContent().build();
    }

}
