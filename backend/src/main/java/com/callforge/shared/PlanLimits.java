package com.callforge.shared;

import java.util.Set;
import java.util.UUID;

/**
 * Limits of a workspace's subscription plan, implemented by the billing module. Without billing configured
 * nothing is limited. Lives here so that the modules that enforce limits need not depend on billing.
 */
public interface PlanLimits {

    /** How many more leads the workspace may create; {@link Integer#MAX_VALUE} without a limit. */
    int remainingLeads(java.util.UUID workspaceId);

    /** Throws {@link ForbiddenException} with code {@code plan-limit-leads} if the leads would not fit. */
    default void requireLeadCapacity(UUID workspaceId, int adding) {
        if (remainingLeads(workspaceId) < adding) {
            throw new ForbiddenException("plan-limit-leads",
                    "Your plan's lead limit is reached. Upgrade the plan or archive leads you no longer need.");
        }
    }

    /** Throws {@link ForbiddenException} with code {@code plan-limit-seats} if the plan has no free seat. */
    void requireSeat(UUID workspaceId);

    /** Feature keys (see the platform module's {@code Feature}) that the workspace's plan does not include. */
    Set<String> lockedFeatures(UUID workspaceId);
}
