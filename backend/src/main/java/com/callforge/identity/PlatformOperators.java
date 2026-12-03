package com.callforge.identity;

import com.callforge.shared.ForbiddenException;
import com.callforge.shared.NotFoundException;
import com.callforge.shared.UserPrincipal;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Who may use the platform administration: the accounts whose e-mail addresses are listed in
 * {@code callforge.platform.operator-emails}. Kept in configuration rather than in the database, so
 * no request, bug or compromised account can grant itself operator rights.
 */
@Component
public class PlatformOperators {

    private final Set<String> emails;
    private final boolean require2fa;
    private final TwoFactor twoFactor;
    private final UserAccounts accounts;

    PlatformOperators(@Value("${callforge.platform.operator-emails:}") String emails,
                      @Value("${callforge.platform.require-2fa:true}") boolean require2fa,
                      TwoFactor twoFactor, UserAccounts accounts) {
        this.emails = Arrays.stream(emails.split(",")).map(String::trim).filter(e -> !e.isEmpty())
                .map(e -> e.toLowerCase(Locale.ROOT)).collect(Collectors.toUnmodifiableSet());
        this.require2fa = require2fa;
        this.twoFactor = twoFactor;
        this.accounts = accounts;
    }

    public boolean isOperator(String email) {
        return emails.contains(email.toLowerCase(Locale.ROOT));
    }

    public boolean isOperator(UUID userId) {
        return accounts.findById(userId).map(u -> isOperator(u.email())).orElse(false);
    }

    /**
     * Guards every platform endpoint. Others get 404, so the administration does not announce
     * itself; operators without two-factor authentication are refused until they enable it.
     */
    public void require(UserPrincipal principal) {
        if (!isOperator(principal.email())) throw new NotFoundException("Resource", "platform");
        if (require2fa && !twoFactor.isEnabled(principal.id())) {
            throw new ForbiddenException("operator-2fa-required",
                    "Platform operators must enable two-factor authentication first.");
        }
    }
}
