package com.callforge.pipeline;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface PipelineRepository extends JpaRepository<Pipeline, UUID> {
    List<Pipeline> findByWorkspaceIdOrderByCreatedAt(UUID workspaceId);

    Optional<Pipeline> findByIdAndWorkspaceId(UUID id, UUID workspaceId);

    Optional<Pipeline> findByWorkspaceIdAndDefaultPipelineTrue(UUID workspaceId);
}

interface StageRepository extends JpaRepository<Stage, UUID> {
    List<Stage> findByWorkspaceIdOrderBySortOrder(UUID workspaceId);

    List<Stage> findByPipelineIdOrderBySortOrder(UUID pipelineId);

    Optional<Stage> findByIdAndWorkspaceId(UUID id, UUID workspaceId);
}

interface DealRepository extends JpaRepository<Deal, UUID> {
    Optional<Deal> findByIdAndWorkspaceId(UUID id, UUID workspaceId);

    List<Deal> findByWorkspaceIdAndLeadIdOrderByCreatedAtDesc(UUID workspaceId, UUID leadId);

    boolean existsBySourceCallId(UUID sourceCallId);

    boolean existsByStageId(UUID stageId);

    @Query("""
            select d from Deal d where d.workspaceId = :workspaceId and d.pipelineId = :pipelineId
               and (:ownerId is null or d.ownerId = :ownerId)
               and (d.status = com.callforge.pipeline.DealStatus.OPEN or d.updatedAt >= :closedSince)
             order by d.position, d.createdAt
            """)
    List<Deal> board(UUID workspaceId, UUID pipelineId, UUID ownerId, java.time.Instant closedSince);

    @Query("select coalesce(max(d.position), 0) from Deal d where d.stageId = :stageId")
    double maxPosition(UUID stageId);

    @Query("""
            select d from Deal d where d.workspaceId = :workspaceId and d.leadId = :leadId
               and d.status = com.callforge.pipeline.DealStatus.OPEN order by d.createdAt desc
            """)
    List<Deal> openForLead(UUID workspaceId, UUID leadId);
}

interface DealStageChangeRepository extends JpaRepository<DealStageChange, UUID> {
    List<DealStageChange> findByDealIdOrderByChangedAt(UUID dealId);
}
