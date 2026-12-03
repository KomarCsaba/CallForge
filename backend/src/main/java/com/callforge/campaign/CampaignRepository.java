package com.callforge.campaign;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface CampaignRepository extends JpaRepository<Campaign, UUID> {
    Optional<Campaign> findByIdAndWorkspaceId(UUID id, UUID workspaceId);

    List<Campaign> findByWorkspaceIdOrderByCreatedAtDesc(UUID workspaceId);
}
