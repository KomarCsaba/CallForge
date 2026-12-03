package com.callforge.proposal;

import org.jspecify.annotations.Nullable;

import java.math.BigDecimal;
import java.util.UUID;

/** Published when the customer accepts a proposal version on the public page. */
public record ProposalAccepted(UUID workspaceId, UUID proposalId, String number, UUID leadId, @Nullable UUID dealId,
                               @Nullable UUID ownerId, int versionNo, BigDecimal netTotal, String currency) {
}
