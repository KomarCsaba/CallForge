package com.callforge.workspace;

import java.time.Instant;
import java.util.UUID;

public record MemberSummary(UUID userId, String email, String fullName, WorkspaceRole role,
                            Integer dailyCallGoal, Instant joinedAt) {
}
