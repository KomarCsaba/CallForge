package com.callforge.ai;

import com.callforge.ai.AiModel.AiStatus;
import com.callforge.ai.AiModel.CompanyBrief;
import com.callforge.ai.AiModel.EmailDraft;
import com.callforge.ai.AiModel.EmailRequest;
import com.callforge.ai.AiModel.LeadScore;
import com.callforge.ai.AiModel.LeadTaskRequest;
import com.callforge.ai.AiModel.NoteSummary;
import com.callforge.ai.AiModel.ObjectionHelp;
import com.callforge.ai.AiModel.ObjectionRequest;
import com.callforge.ai.AiModel.ScriptDraft;
import com.callforge.ai.AiModel.ScriptRequest;
import com.callforge.workspace.WorkspaceAccess;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
class AiController {

    private final AiAssistant ai;

    AiController(AiAssistant ai) {
        this.ai = ai;
    }

    @GetMapping("/ai/status")
    AiStatus status(WorkspaceAccess access) {
        return ai.status(access);
    }

    @PostMapping("/leads/{leadId}/ai/score")
    LeadScore score(WorkspaceAccess access, @PathVariable UUID leadId, @Valid @RequestBody LeadTaskRequest body) {
        return ai.scoreLead(access, leadId, body);
    }

    @PostMapping("/leads/{leadId}/ai/brief")
    CompanyBrief brief(WorkspaceAccess access, @PathVariable UUID leadId, @Valid @RequestBody LeadTaskRequest body) {
        return ai.brief(access, leadId, body);
    }

    @PostMapping("/leads/{leadId}/ai/email")
    EmailDraft email(WorkspaceAccess access, @PathVariable UUID leadId, @Valid @RequestBody EmailRequest body) {
        return ai.email(access, leadId, body);
    }

    @PostMapping("/leads/{leadId}/ai/note-summary")
    NoteSummary noteSummary(WorkspaceAccess access, @PathVariable UUID leadId, @Valid @RequestBody LeadTaskRequest body) {
        return ai.summarizeNotes(access, leadId, body);
    }

    @PostMapping("/ai/script")
    ScriptDraft script(WorkspaceAccess access, @Valid @RequestBody ScriptRequest body) {
        return ai.script(access, body);
    }

    @PostMapping("/ai/objection")
    ObjectionHelp objection(WorkspaceAccess access, @Valid @RequestBody ObjectionRequest body) {
        return ai.objection(access, body);
    }
}
