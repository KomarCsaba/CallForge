package com.callforge.lead;

import org.jspecify.annotations.Nullable;

import java.util.UUID;

/**
 * Published when leads get a new owner through someone else's action (create, edit or bulk assign).
 * {@code companyName} is set when a single lead was assigned.
 */
public record LeadsAssigned(UUID workspaceId, UUID ownerId, UUID assignedBy, int count, @Nullable UUID leadId,
                            @Nullable String companyName) {
}
