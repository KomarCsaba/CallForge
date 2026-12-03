package com.callforge.proposal;

import org.jspecify.annotations.Nullable;

import java.util.UUID;

/** Published when the customer first views, accepts or rejects a proposal (e.g. for notifications). */
public record ProposalActivity(UUID workspaceId, UUID proposalId, String number, String title, @Nullable UUID ownerId,
                               ProposalStatus status, UUID leadId, @Nullable UUID dealId) {
}
