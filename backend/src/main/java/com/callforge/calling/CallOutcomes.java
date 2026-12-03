package com.callforge.calling;

import com.callforge.shared.ConflictException;
import com.callforge.shared.NotFoundException;
import com.callforge.workspace.Permission;
import com.callforge.workspace.WorkspaceAccess;
import com.callforge.workspace.WorkspaceCreated;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Locale;
import java.util.UUID;

/** Workspace-specific, customizable call outcomes. */
@Service
@Transactional(readOnly = true)
public class CallOutcomes {

    private final CallOutcomeRepository outcomes;

    CallOutcomes(CallOutcomeRepository outcomes) {
        this.outcomes = outcomes;
    }

    /** Seeds the default outcomes inside the workspace-creating transaction. */
    @EventListener
    @Transactional
    void on(WorkspaceCreated event) {
        DefaultOutcomes.all().forEach((code, definition) -> {
            CallOutcome outcome = new CallOutcome(event.workspaceId(), code);
            outcome.apply(definition);
            outcomes.save(outcome);
        });
    }

    public List<OutcomeView> list(WorkspaceAccess access) {
        access.require(Permission.VIEW_DATA);
        return outcomes.findByWorkspaceIdOrderBySortOrder(access.workspaceId()).stream().map(CallOutcome::toView).toList();
    }

    @Transactional
    public OutcomeView create(WorkspaceAccess access, String code, OutcomeDefinition definition) {
        access.require(Permission.MANAGE_CAMPAIGNS);
        String normalized = code.trim().toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]+", "_");
        if (outcomes.existsByWorkspaceIdAndCode(access.workspaceId(), normalized)) {
            throw new ConflictException("An outcome with this code already exists");
        }
        CallOutcome outcome = new CallOutcome(access.workspaceId(), normalized);
        outcome.apply(definition);
        return outcomes.save(outcome).toView();
    }

    @Transactional
    public OutcomeView update(WorkspaceAccess access, UUID id, OutcomeDefinition definition) {
        access.require(Permission.MANAGE_CAMPAIGNS);
        CallOutcome outcome = outcomes.findByIdAndWorkspaceId(id, access.workspaceId())
                .orElseThrow(() -> new NotFoundException("Call outcome", id));
        outcome.apply(definition);
        return outcome.toView();
    }
}
