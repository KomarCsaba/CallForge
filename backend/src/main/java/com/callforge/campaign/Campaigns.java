package com.callforge.campaign;

import com.callforge.shared.BadRequestException;
import com.callforge.shared.ConflictException;
import com.callforge.shared.ForbiddenException;
import com.callforge.shared.NotFoundException;
import com.callforge.workspace.Permission;
import com.callforge.workspace.WorkspaceAccess;
import com.callforge.workspace.Workspaces;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/** Public API of the campaign module. */
@Service
@Transactional(readOnly = true)
public class Campaigns {

    private final CampaignRepository campaigns;
    private final Workspaces workspaces;

    Campaigns(CampaignRepository campaigns, Workspaces workspaces) {
        this.campaigns = campaigns;
        this.workspaces = workspaces;
    }

    public List<CampaignView> list(WorkspaceAccess access) {
        access.require(Permission.VIEW_DATA);
        return campaigns.findByWorkspaceIdOrderByCreatedAtDesc(access.workspaceId()).stream()
                .map(Campaign::toView).toList();
    }

    public CampaignView get(WorkspaceAccess access, UUID id) {
        access.require(Permission.VIEW_DATA);
        return load(access.workspaceId(), id).toView();
    }

    /** Campaign the caller may call in right now; used by the calling engine. */
    public CampaignView requireCallable(WorkspaceAccess access, UUID id) {
        access.require(Permission.MAKE_CALLS);
        CampaignView view = load(access.workspaceId(), id).toView();
        if (view.status() != CampaignStatus.ACTIVE) {
            throw new ConflictException("Campaign is not active");
        }
        if (!view.allows(access.userId())) {
            throw new ForbiddenException("You are not a member of this campaign");
        }
        return view;
    }

    public CampaignView byId(UUID workspaceId, UUID id) {
        return load(workspaceId, id).toView();
    }

    @Transactional
    public CampaignView create(WorkspaceAccess access, CampaignCommand cmd) {
        access.require(Permission.MANAGE_CAMPAIGNS);
        validateMembers(access, cmd);
        Campaign campaign = new Campaign(access.workspaceId(), access.userId());
        campaign.apply(cmd);
        return campaigns.save(campaign).toView();
    }

    @Transactional
    public CampaignView update(WorkspaceAccess access, UUID id, CampaignCommand cmd) {
        access.require(Permission.MANAGE_CAMPAIGNS);
        validateMembers(access, cmd);
        Campaign campaign = load(access.workspaceId(), id);
        campaign.apply(cmd);
        return campaign.toView();
    }

    @Transactional
    public CampaignView changeStatus(WorkspaceAccess access, UUID id, CampaignStatus status) {
        access.require(Permission.MANAGE_CAMPAIGNS);
        Campaign campaign = load(access.workspaceId(), id);
        campaign.changeStatus(status);
        return campaign.toView();
    }

    private void validateMembers(WorkspaceAccess access, CampaignCommand cmd) {
        if (cmd.memberIds() == null) return;
        for (UUID member : cmd.memberIds()) {
            if (!workspaces.isMember(access.workspaceId(), member)) {
                throw new BadRequestException("Not a workspace member: " + member);
            }
        }
    }

    private Campaign load(UUID workspaceId, UUID id) {
        return campaigns.findByIdAndWorkspaceId(id, workspaceId).orElseThrow(() -> new NotFoundException("Campaign", id));
    }
}
