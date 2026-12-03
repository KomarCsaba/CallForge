package com.callforge.shared;

import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

import java.io.Serializable;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * Authenticated user stored in the HTTP session. Workspace roles are not part of the
 * principal: they are resolved per request, so a role change takes effect immediately.
 */
public record UserPrincipal(UUID id, String email, String fullName, String passwordHash)
        implements UserDetails, Serializable {

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        return List.of();
    }

    @Override
    public String getPassword() {
        return passwordHash;
    }

    @Override
    public String getUsername() {
        return email;
    }

    /** Copy without the password hash, safe to keep in the session. */
    public UserPrincipal withoutCredentials() {
        return new UserPrincipal(id, email, fullName, null);
    }
}
