package com.callforge.calling;

import org.jspecify.annotations.Nullable;

import com.callforge.calling.CallingEngine.CallView;
import com.callforge.calling.CallingEngine.CompleteCall;
import com.callforge.calling.CallingEngine.NextLeadResponse;
import com.callforge.calling.CallingEngine.SessionView;
import com.callforge.calling.CallingEngine.StartCall;
import com.callforge.lead.LeadCommands.LeadFilter;
import com.callforge.lead.LeadStatus;
import com.callforge.workspace.WorkspaceAccess;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@Tag(name = "Calling")
@RestController
@RequestMapping("/api/v1")
class CallingController {

    private final CallingEngine engine;
    private final CallOutcomes outcomes;

    CallingController(CallingEngine engine, CallOutcomes outcomes) {
        this.engine = engine;
        this.outcomes = outcomes;
    }

    record StartSessionRequest(@NotNull UUID campaignId) {
    }

    @PostMapping("/call-sessions")
    @ResponseStatus(HttpStatus.CREATED)
    SessionView startSession(WorkspaceAccess access, @Valid @RequestBody StartSessionRequest body) {
        return engine.startSession(access, body.campaignId());
    }

    @GetMapping("/call-sessions/{id}")
    SessionView session(WorkspaceAccess access, @PathVariable UUID id) {
        return engine.session(access, id);
    }

    @PostMapping("/call-sessions/{id}/next")
    NextLeadResponse next(WorkspaceAccess access, @PathVariable UUID id) {
        return engine.next(access, id);
    }

    record SkipRequest(@NotNull UUID queueItemId) {
    }

    @PostMapping("/call-sessions/{id}/skip")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void skip(WorkspaceAccess access, @PathVariable UUID id, @Valid @RequestBody SkipRequest body) {
        engine.skip(access, id, body.queueItemId());
    }

    @PostMapping("/call-sessions/{id}/end")
    SessionView end(WorkspaceAccess access, @PathVariable UUID id) {
        return engine.endSession(access, id);
    }

    @PostMapping("/calls")
    @ResponseStatus(HttpStatus.CREATED)
    CallView startCall(WorkspaceAccess access, @RequestBody StartCall body) {
        return engine.startCall(access, body);
    }

    @PostMapping("/calls/{id}/complete")
    CallView complete(WorkspaceAccess access, @PathVariable UUID id, @RequestBody CompleteCall body) {
        return engine.completeCall(access, id, body);
    }

    @GetMapping("/leads/{leadId}/calls")
    List<CallView> leadCalls(WorkspaceAccess access, @PathVariable UUID leadId) {
        return engine.leadHistory(access, leadId);
    }

    // ------------------------------------------------------------------ campaign queue

    record EnqueueRequest(@Nullable List<UUID> leadIds, @Nullable String q, @Nullable LeadStatus status, @Nullable UUID ownerId, @Nullable Boolean unassigned) {
    }

    record EnqueueResult(int added) {
    }

    @PostMapping("/campaigns/{campaignId}/queue")
    EnqueueResult enqueue(WorkspaceAccess access, @PathVariable UUID campaignId, @RequestBody EnqueueRequest body) {
        LeadFilter filter = body.leadIds() == null || body.leadIds().isEmpty()
                ? new LeadFilter(body.q(), body.status(), body.ownerId(), body.unassigned(), false, null, false)
                : null;
        return new EnqueueResult(engine.enqueue(access, campaignId, body.leadIds(), filter));
    }

    @GetMapping("/campaigns/{campaignId}/queue/stats")
    QueueStats queueStats(WorkspaceAccess access, @PathVariable UUID campaignId) {
        return engine.queueStats(access, campaignId);
    }

    @DeleteMapping("/campaigns/{campaignId}/queue/{leadId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void removeFromQueue(WorkspaceAccess access, @PathVariable UUID campaignId, @PathVariable UUID leadId) {
        engine.removeFromQueue(access, campaignId, leadId);
    }

    // ------------------------------------------------------------------ outcomes

    @GetMapping("/call-outcomes")
    List<OutcomeView> outcomes(WorkspaceAccess access) {
        return outcomes.list(access);
    }

    record CreateOutcomeRequest(@NotBlank String code, @Valid @NotNull OutcomeDefinition definition) {
    }

    @PostMapping("/call-outcomes")
    @ResponseStatus(HttpStatus.CREATED)
    OutcomeView createOutcome(WorkspaceAccess access, @Valid @RequestBody CreateOutcomeRequest body) {
        return outcomes.create(access, body.code(), body.definition());
    }

    @PutMapping("/call-outcomes/{id}")
    OutcomeView updateOutcome(WorkspaceAccess access, @PathVariable UUID id, @Valid @RequestBody OutcomeDefinition body) {
        return outcomes.update(access, id, body);
    }
}
