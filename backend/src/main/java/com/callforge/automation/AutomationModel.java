package com.callforge.automation;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Rule definitions and views. */
public final class AutomationModel {

    private AutomationModel() {
    }

    public enum TriggerType {
        CALL_COMPLETED(Set.of("outcomeCode", "positive", "reachedContact", "campaignId", "actorId", "ownerId", "leadStatus")),
        DEAL_STAGE_CHANGED(Set.of("stageId", "fromStageId", "status", "value", "ownerId", "actorId")),
        PROPOSAL_VIEWED(Set.of("ownerId")),
        PROPOSAL_ACCEPTED(Set.of("netTotal", "ownerId", "dealId")),
        PROPOSAL_REJECTED(Set.of("ownerId")),
        LEADS_ASSIGNED(Set.of("ownerId", "actorId", "count"));

        /** Facts a condition may test for this trigger. */
        final Set<String> fields;

        TriggerType(Set<String> fields) {
            this.fields = fields;
        }
    }

    public enum Operator { EQUALS, NOT_EQUALS, IN, IS_TRUE, IS_FALSE, GREATER_THAN, LESS_THAN, IS_SET }

    public enum ActionType { CREATE_TASK, SET_LEAD_STATUS, SET_LEAD_PRIORITY, ADD_TO_CAMPAIGN, NOTIFY }

    public enum RunStatus { QUEUED, RUNNING, RETRYING, SUCCEEDED, FAILED, SKIPPED }

    /** {@code value} is a string; IN takes a comma-separated list. */
    public record Condition(@NotBlank String field, @NotNull Operator op, @Nullable @Size(max = 500) String value) {
    }

    /**
     * Parameters by type. CREATE_TASK: title (may use {{company}}), taskType, dueInHours, assignee
     * ("owner", "actor" or a user id). SET_LEAD_STATUS: status. SET_LEAD_PRIORITY: priority (0–3).
     * ADD_TO_CAMPAIGN: campaignId. NOTIFY: recipient ("owner", "actor" or a user id), message.
     */
    public record Action(@NotNull ActionType type, Map<String, String> params) {
    }

    public record SaveRule(@NotBlank @Size(max = 200) String name, @Nullable @Size(max = 1000) String description,
                           boolean enabled, @NotNull TriggerType trigger,
                           @Valid @Size(max = 10) List<Condition> conditions,
                           @Valid @NotNull @Size(min = 1, max = 5) List<Action> actions, @Nullable Long version) {
    }

    public record RuleView(UUID id, String name, @Nullable String description, boolean enabled, TriggerType trigger,
                           List<Condition> conditions, List<Action> actions, UUID createdBy, int runCount,
                           int failureCount, @Nullable Instant lastRunAt, Instant updatedAt, long version) {
    }

    public record RunView(UUID id, UUID ruleId, String ruleName, TriggerType trigger, @Nullable UUID subjectId,
                          Map<String, Object> facts, RunStatus status, @Nullable String skipReason, int attempts,
                          @Nullable Instant nextAttemptAt, @Nullable String error, @Nullable List<String> result,
                          Instant createdAt, @Nullable Instant finishedAt) {
    }

    /** Dry run of a rule's conditions against sample facts. */
    public record TestRequest(@NotNull TriggerType trigger, @Valid List<Condition> conditions, Map<String, Object> facts) {
    }

    public record TestResult(boolean matches, List<String> failedConditions) {
    }
}
