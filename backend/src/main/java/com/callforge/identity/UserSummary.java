package com.callforge.identity;

import java.util.UUID;

/** Public, credential-free view of a user account. */
public record UserSummary(UUID id, String email, String fullName, String locale) {
}
