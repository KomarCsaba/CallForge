package com.callforge.proposal;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface ProposalRepository extends JpaRepository<Proposal, UUID> {
    Optional<Proposal> findByIdAndWorkspaceId(UUID id, UUID workspaceId);

    Optional<Proposal> findByPublicToken(String publicToken);

    List<Proposal> findByWorkspaceIdAndLeadIdOrderByCreatedAtDesc(UUID workspaceId, UUID leadId);

    @Query("""
            select p from Proposal p where p.workspaceId = :workspaceId
               and (:status is null or p.status = :status)
               and (:ownerId is null or p.ownerId = :ownerId)
             order by p.createdAt desc
            """)
    List<Proposal> search(UUID workspaceId, ProposalStatus status, UUID ownerId);
}

interface ProposalVersionRepository extends JpaRepository<ProposalVersion, UUID> {
    List<ProposalVersion> findByProposalIdOrderByVersionNoDesc(UUID proposalId);

    Optional<ProposalVersion> findByProposalIdAndVersionNo(UUID proposalId, int versionNo);
}

interface ProposalEventRepository extends JpaRepository<ProposalEvent, UUID> {
    List<ProposalEvent> findByProposalIdOrderByCreatedAtDesc(UUID proposalId);
}

interface BrandingRepository extends JpaRepository<Branding, UUID> {
}
