package com.callforge.workspace;

import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.UUID;

public record MemberSummary(UUID userId, String email, String fullName, WorkspaceRole role,
                            @Nullable Integer dailyCallGoal, Instant joinedAt) {
}
