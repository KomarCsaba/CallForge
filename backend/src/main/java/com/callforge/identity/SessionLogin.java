package com.callforge.identity;

import com.callforge.shared.UserPrincipal;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.stereotype.Component;

/** Logs a freshly registered user in without a second round trip. */
@Component
public class SessionLogin {

    private final SecurityContextRepository repository;

    SessionLogin(SecurityContextRepository repository) {
        this.repository = repository;
    }

    public void login(UserSummary user, HttpServletRequest request, HttpServletResponse response) {
        UserPrincipal principal = new UserPrincipal(user.id(), user.email(), user.fullName(), null);
        if (request.getSession(false) != null) {
            request.changeSessionId();
        }
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(principal, null, principal.getAuthorities()));
        SecurityContextHolder.setContext(context);
        repository.saveContext(context, request, response);
    }
}
