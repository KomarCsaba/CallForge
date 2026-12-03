package com.callforge.calling;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface CallOutcomeRepository extends JpaRepository<CallOutcome, UUID> {
    List<CallOutcome> findByWorkspaceIdOrderBySortOrder(UUID workspaceId);

    Optional<CallOutcome> findByIdAndWorkspaceId(UUID id, UUID workspaceId);

    boolean existsByWorkspaceIdAndCode(UUID workspaceId, String code);
}

interface QueueItemRepository extends JpaRepository<QueueItem, UUID> {
    Optional<QueueItem> findByIdAndWorkspaceId(UUID id, UUID workspaceId);

    Optional<QueueItem> findByCampaignIdAndLeadId(UUID campaignId, UUID leadId);
}

interface CallSessionRepository extends JpaRepository<CallSession, UUID> {
    Optional<CallSession> findByIdAndWorkspaceId(UUID id, UUID workspaceId);
}

interface CallRepository extends JpaRepository<Call, UUID> {
    Optional<Call> findByIdAndWorkspaceId(UUID id, UUID workspaceId);

    List<Call> findTop20ByWorkspaceIdAndLeadIdOrderByStartedAtDesc(UUID workspaceId, UUID leadId);

    long countBySessionIdAndOutcomeIdIsNotNull(UUID sessionId);
}
