package com.callforge.script;

import com.callforge.script.ScriptViews.CallScript;
import com.callforge.script.ScriptViews.ObjectionView;
import com.callforge.script.ScriptViews.SaveObjection;
import com.callforge.script.ScriptViews.SaveScript;
import com.callforge.script.ScriptViews.ScriptDetails;
import com.callforge.script.ScriptViews.ScriptSummary;
import com.callforge.script.ScriptViews.ScriptVersionView;
import com.callforge.script.ScriptViews.VersionStats;
import com.callforge.workspace.WorkspaceAccess;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@Tag(name = "Scripts")
@RestController
@RequestMapping("/api/v1")
class ScriptController {

    private final Scripts scripts;

    ScriptController(Scripts scripts) {
        this.scripts = scripts;
    }

    @GetMapping("/scripts")
    List<ScriptSummary> list(WorkspaceAccess access) {
        return scripts.list(access);
    }

    @PostMapping("/scripts")
    @ResponseStatus(HttpStatus.CREATED)
    ScriptDetails create(WorkspaceAccess access, @Valid @RequestBody SaveScript body) {
        return scripts.create(access, body);
    }

    @GetMapping("/scripts/{id}")
    ScriptDetails get(WorkspaceAccess access, @PathVariable UUID id) {
        return scripts.get(access, id);
    }

    @PutMapping("/scripts/{id}")
    ScriptDetails update(WorkspaceAccess access, @PathVariable UUID id, @Valid @RequestBody SaveScript body) {
        return scripts.update(access, id, body);
    }

    record ArchiveRequest(boolean archived) {
    }

    @PostMapping("/scripts/{id}/archive")
    ScriptSummary archive(WorkspaceAccess access, @PathVariable UUID id, @RequestBody ArchiveRequest body) {
        return scripts.archive(access, id, body.archived());
    }

    @GetMapping("/scripts/{id}/versions/{versionNo}")
    ScriptVersionView version(WorkspaceAccess access, @PathVariable UUID id, @PathVariable int versionNo) {
        return scripts.version(access, id, versionNo);
    }

    @GetMapping("/scripts/{id}/stats")
    List<VersionStats> stats(WorkspaceAccess access, @PathVariable UUID id) {
        return scripts.stats(access, id);
    }

    record AssignRequest(@Nullable UUID scriptId) {
    }

    @PutMapping("/campaigns/{campaignId}/script")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void assign(WorkspaceAccess access, @PathVariable UUID campaignId, @RequestBody AssignRequest body) {
        scripts.assign(access, campaignId, body.scriptId());
    }

    @GetMapping("/campaigns/{campaignId}/script")
    ResponseEntity<CallScript> forCampaign(WorkspaceAccess access, @PathVariable UUID campaignId) {
        return scripts.forCampaign(access, campaignId).map(ResponseEntity::ok).orElseGet(() -> ResponseEntity.noContent().build());
    }

    @GetMapping("/objections")
    List<ObjectionView> objections(WorkspaceAccess access) {
        return scripts.objections(access);
    }

    @PostMapping("/objections")
    @ResponseStatus(HttpStatus.CREATED)
    ObjectionView createObjection(WorkspaceAccess access, @Valid @RequestBody SaveObjection body) {
        return scripts.createObjection(access, body);
    }

    @PutMapping("/objections/{id}")
    ObjectionView updateObjection(WorkspaceAccess access, @PathVariable UUID id, @Valid @RequestBody SaveObjection body) {
        return scripts.updateObjection(access, id, body);
    }

    @DeleteMapping("/objections/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void deleteObjection(WorkspaceAccess access, @PathVariable UUID id) {
        scripts.deleteObjection(access, id);
    }
}
