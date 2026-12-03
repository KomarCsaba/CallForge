package com.callforge.identity;

import com.callforge.shared.AuditEvent;
import com.callforge.shared.UserPrincipal;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.session.FindByIndexNameSessionRepository;
import org.springframework.session.Session;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/** The signed-in user's own security settings: password and two-factor authentication. */
@Tag(name = "Account security")
@RestController
@RequestMapping("/api/v1/me")
class AccountSecurityController {

    private final TwoFactor twoFactor;
    private final UserAccounts accounts;
    private final FindByIndexNameSessionRepository<? extends Session> sessions;
    private final ApplicationEventPublisher events;

    AccountSecurityController(TwoFactor twoFactor, UserAccounts accounts,
                              FindByIndexNameSessionRepository<? extends Session> sessions, ApplicationEventPublisher events) {
        this.twoFactor = twoFactor;
        this.accounts = accounts;
        this.sessions = sessions;
        this.events = events;
    }

    record SecurityStatus(boolean twoFactorEnabled, int recoveryCodesRemaining) {
    }

    record CodeRequest(@NotBlank @Size(max = 20) String code) {
    }

    record DisableRequest(@NotBlank String password, @NotBlank @Size(max = 20) String code) {
    }

    record RecoveryCodes(List<String> codes) {
    }

    record PasswordChange(@NotBlank String currentPassword, @NotBlank @Size(min = 10, max = 128) String newPassword) {
    }

    @GetMapping("/security")
    SecurityStatus status(@AuthenticationPrincipal UserPrincipal user) {
        TwoFactor.Status s = twoFactor.status(user.id());
        return new SecurityStatus(s.enabled(), s.recoveryCodesRemaining());
    }

    @PostMapping("/2fa/setup")
    TwoFactor.TotpSetup setup(@AuthenticationPrincipal UserPrincipal user) {
        return twoFactor.beginSetup(user.id());
    }

    @PostMapping("/2fa/enable")
    RecoveryCodes enable(@AuthenticationPrincipal UserPrincipal user, @Valid @RequestBody CodeRequest body, HttpServletRequest request) {
        RecoveryCodes codes = new RecoveryCodes(twoFactor.enable(user.id(), body.code()));
        signOutOtherSessions(user, request);
        return codes;
    }

    @PostMapping("/2fa/disable")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void disable(@AuthenticationPrincipal UserPrincipal user, @Valid @RequestBody DisableRequest body) {
        twoFactor.disable(user.id(), body.password(), body.code());
    }

    @PostMapping("/2fa/recovery-codes")
    RecoveryCodes regenerate(@AuthenticationPrincipal UserPrincipal user, @Valid @RequestBody CodeRequest body) {
        return new RecoveryCodes(twoFactor.regenerateRecoveryCodes(user.id(), body.code()));
    }

    /** Changes the password and signs out every other session of the account. */
    @PostMapping("/password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void changePassword(@AuthenticationPrincipal UserPrincipal user, @Valid @RequestBody PasswordChange body,
                        HttpServletRequest request) {
        accounts.changePassword(user.id(), body.currentPassword(), body.newPassword());
        int ended = signOutOtherSessions(user, request);
        events.publishEvent(AuditEvent.account(user.id(), "auth.password_changed", Map.of("otherSessionsEnded", ended)));
    }

    private int signOutOtherSessions(UserPrincipal user, HttpServletRequest request) {
        String current = request.getSession(false) == null ? null : request.getSession(false).getId();
        int ended = 0;
        for (String id : sessions.findByPrincipalName(user.email()).keySet()) {
            if (!id.equals(current)) {
                sessions.deleteById(id);
                ended++;
            }
        }
        return ended;
    }
}
