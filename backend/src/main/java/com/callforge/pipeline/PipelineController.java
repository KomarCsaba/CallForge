package com.callforge.pipeline;

import com.callforge.pipeline.DealCommands.CreateDeal;
import com.callforge.pipeline.DealCommands.MoveDeal;
import com.callforge.pipeline.DealCommands.SaveDeal;
import com.callforge.pipeline.DealCommands.SavePipeline;
import com.callforge.pipeline.PipelineViews.DealDetails;
import com.callforge.pipeline.PipelineViews.DealView;
import com.callforge.pipeline.PipelineViews.PipelineView;
import com.callforge.workspace.WorkspaceAccess;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@Tag(name = "Pipeline")
@RestController
@RequestMapping("/api/v1")
class PipelineController {

    private final Pipelines pipelines;

    PipelineController(Pipelines pipelines) {
        this.pipelines = pipelines;
    }

    @GetMapping("/pipelines")
    List<PipelineView> pipelines(WorkspaceAccess access) {
        return pipelines.list(access);
    }

    @PostMapping("/pipelines")
    @ResponseStatus(HttpStatus.CREATED)
    PipelineView createPipeline(WorkspaceAccess access, @Valid @RequestBody SavePipeline body) {
        return pipelines.create(access, body);
    }

    @PutMapping("/pipelines/{id}")
    PipelineView updatePipeline(WorkspaceAccess access, @PathVariable UUID id, @Valid @RequestBody SavePipeline body) {
        return pipelines.update(access, id, body);
    }

    @GetMapping("/pipelines/{id}/deals")
    List<DealView> board(WorkspaceAccess access, @PathVariable UUID id, @RequestParam(required = false) @Nullable UUID ownerId) {
        return pipelines.board(access, id, ownerId);
    }

    @PostMapping("/deals")
    @ResponseStatus(HttpStatus.CREATED)
    DealView create(WorkspaceAccess access, @Valid @RequestBody CreateDeal body) {
        return pipelines.create(access, body);
    }

    @GetMapping("/deals/{id}")
    DealDetails get(WorkspaceAccess access, @PathVariable UUID id) {
        return pipelines.get(access, id);
    }

    @PutMapping("/deals/{id}")
    DealView update(WorkspaceAccess access, @PathVariable UUID id, @Valid @RequestBody SaveDeal body) {
        return pipelines.update(access, id, body);
    }

    @PatchMapping("/deals/{id}/stage")
    DealView move(WorkspaceAccess access, @PathVariable UUID id, @Valid @RequestBody MoveDeal body) {
        return pipelines.move(access, id, body);
    }

    @DeleteMapping("/deals/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(WorkspaceAccess access, @PathVariable UUID id) {
        pipelines.delete(access, id);
    }

    @GetMapping("/leads/{leadId}/deals")
    List<DealView> forLead(WorkspaceAccess access, @PathVariable UUID leadId) {
        return pipelines.forLead(access, leadId);
    }
}
