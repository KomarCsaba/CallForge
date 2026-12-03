package com.callforge.campaign;

import com.callforge.workspace.WorkspaceAccess;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@Tag(name = "Campaigns")
@RestController
@RequestMapping("/api/v1/campaigns")
class CampaignController {

    private final Campaigns campaigns;

    CampaignController(Campaigns campaigns) {
        this.campaigns = campaigns;
    }

    @GetMapping
    List<CampaignView> list(WorkspaceAccess access) {
        return campaigns.list(access);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    CampaignView create(WorkspaceAccess access, @Valid @RequestBody CampaignCommand body) {
        return campaigns.create(access, body);
    }

    @GetMapping("/{id}")
    CampaignView get(WorkspaceAccess access, @PathVariable UUID id) {
        return campaigns.get(access, id);
    }

    @PutMapping("/{id}")
    CampaignView update(WorkspaceAccess access, @PathVariable UUID id, @Valid @RequestBody CampaignCommand body) {
        return campaigns.update(access, id, body);
    }

    record StatusRequest(@NotNull CampaignStatus status) {
    }

    @PostMapping("/{id}/status")
    CampaignView status(WorkspaceAccess access, @PathVariable UUID id, @Valid @RequestBody StatusRequest body) {
        return campaigns.changeStatus(access, id, body.status());
    }
}
