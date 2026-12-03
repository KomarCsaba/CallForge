package com.callforge.automation;

import com.callforge.automation.AutomationModel.RuleView;
import com.callforge.automation.AutomationModel.RunStatus;
import com.callforge.automation.AutomationModel.RunView;
import com.callforge.automation.AutomationModel.SaveRule;
import com.callforge.automation.AutomationModel.TestRequest;
import com.callforge.automation.AutomationModel.TestResult;
import com.callforge.shared.Page;
import com.callforge.workspace.WorkspaceAccess;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@Tag(name = "Automation")
@RestController
@RequestMapping("/api/v1")
class AutomationController {

    private final Automations automations;

    AutomationController(Automations automations) {
        this.automations = automations;
    }

    record EnabledRequest(boolean enabled) {
    }

    @GetMapping("/automations")
    List<RuleView> list(WorkspaceAccess access) {
        return automations.list(access);
    }

    @PostMapping("/automations")
    @ResponseStatus(HttpStatus.CREATED)
    RuleView create(WorkspaceAccess access, @Valid @RequestBody SaveRule body) {
        return automations.create(access, body);
    }

    @GetMapping("/automations/{id}")
    RuleView get(WorkspaceAccess access, @PathVariable UUID id) {
        return automations.get(access, id);
    }

    @PutMapping("/automations/{id}")
    RuleView update(WorkspaceAccess access, @PathVariable UUID id, @Valid @RequestBody SaveRule body) {
        return automations.update(access, id, body);
    }

    @PutMapping("/automations/{id}/enabled")
    RuleView setEnabled(WorkspaceAccess access, @PathVariable UUID id, @RequestBody EnabledRequest body) {
        return automations.setEnabled(access, id, body.enabled());
    }

    @DeleteMapping("/automations/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(WorkspaceAccess access, @PathVariable UUID id) {
        automations.delete(access, id);
    }

    @PostMapping("/automations/test")
    TestResult test(WorkspaceAccess access, @Valid @RequestBody TestRequest body) {
        return automations.test(access, body);
    }

    @GetMapping("/automation-runs")
    Page<RunView> runs(WorkspaceAccess access, @RequestParam(required = false) @Nullable UUID ruleId,
                       @RequestParam(required = false) @Nullable RunStatus status,
                       @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "25") int size) {
        return automations.runs(access, ruleId, status, Math.max(0, page), Math.clamp(size, 1, 100));
    }

    @PostMapping("/automation-runs/{id}/retry")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void retry(WorkspaceAccess access, @PathVariable UUID id) {
        automations.retry(access, id);
    }
}
