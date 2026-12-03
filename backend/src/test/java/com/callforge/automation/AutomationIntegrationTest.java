package com.callforge.automation;

import com.callforge.automation.AutomationModel.Action;
import com.callforge.automation.AutomationModel.ActionType;
import com.callforge.automation.AutomationModel.Condition;
import com.callforge.automation.AutomationModel.Operator;
import com.callforge.automation.AutomationModel.RuleView;
import com.callforge.automation.AutomationModel.RunStatus;
import com.callforge.automation.AutomationModel.RunView;
import com.callforge.automation.AutomationModel.SaveRule;
import com.callforge.automation.AutomationModel.TestRequest;
import com.callforge.automation.AutomationModel.TriggerType;
import com.callforge.followup.TaskView;
import com.callforge.followup.Tasks;
import com.callforge.lead.LeadCommands.BulkAction;
import com.callforge.lead.LeadCommands.BulkUpdate;
import com.callforge.lead.Leads;
import com.callforge.shared.BadRequestException;
import com.callforge.support.Fixtures;
import com.callforge.support.IntegrationTest;
import com.callforge.workspace.WorkspaceAccess;
import com.callforge.workspace.WorkspaceRole;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

class AutomationIntegrationTest extends IntegrationTest {

    @Autowired Fixtures fixtures;
    @Autowired Automations automations;
    @Autowired AutomationEngine engine;
    @Autowired Tasks tasks;
    @Autowired Leads leads;
    @Autowired JdbcClient jdbc;

    private RuleView taskRule(WorkspaceAccess access, TriggerType trigger, List<Condition> conditions) {
        return automations.create(access, new SaveRule("Follow up", null, true, trigger, conditions,
                List.of(new Action(ActionType.CREATE_TASK, Map.of("title", "Follow up {{company}}", "dueInHours", "2"))), null));
    }

    private List<RunView> runs(WorkspaceAccess access, UUID ruleId) {
        return automations.runs(access, ruleId, null, 0, 50).items();
    }

    private RunView awaitRun(WorkspaceAccess access, UUID ruleId, RunStatus status) {
        await().atMost(Duration.ofSeconds(15)).until(() -> {
            engine.processDueRuns();
            return runs(access, ruleId).stream().anyMatch(r -> r.status() == status);
        });
        return runs(access, ruleId).stream().filter(r -> r.status() == status).findFirst().orElseThrow();
    }

    private static Map<String, Object> callFacts(UUID lead, boolean positive) {
        Map<String, Object> facts = new HashMap<>();
        facts.put("leadId", lead.toString());
        facts.put("positive", positive);
        facts.put("outcomeCode", positive ? "INTERESTED" : "NO_ANSWER");
        return facts;
    }

    @Test
    void matchingEventRunsTheRuleOnceAndOnlyOnce() {
        WorkspaceAccess owner = fixtures.newWorkspace();
        UUID lead = fixtures.lead(owner, "Auto Kft.", Fixtures.nextPhone());
        RuleView rule = taskRule(owner, TriggerType.CALL_COMPLETED, List.of(new Condition("positive", Operator.IS_TRUE, null)));

        engine.trigger(owner.workspaceId(), TriggerType.CALL_COMPLETED, "call:no", lead, callFacts(lead, false));
        engine.trigger(owner.workspaceId(), TriggerType.CALL_COMPLETED, "call:1", lead, callFacts(lead, true));
        engine.trigger(owner.workspaceId(), TriggerType.CALL_COMPLETED, "call:1", lead, callFacts(lead, true)); // redelivered

        RunView run = awaitRun(owner, rule.id(), RunStatus.SUCCEEDED);
        assertThat(runs(owner, rule.id())).hasSize(1);
        assertThat(run.facts()).containsEntry("company", "Auto Kft.").containsEntry("leadStatus", "NEW");
        assertThat(run.result()).containsExactly("Task created: Follow up Auto Kft.");
        List<TaskView> created = tasks.forLead(owner, lead);
        assertThat(created).singleElement().satisfies(t -> {
            assertThat(t.title()).isEqualTo("Follow up Auto Kft.");
            assertThat(t.assignedTo()).isEqualTo(owner.userId()); // unowned lead: falls back to the rule owner
        });
        assertThat(automations.get(owner, rule.id()).runCount()).isEqualTo(1);
    }

    @Test
    void sameLeadWithinTheCooldownIsSkippedAsLoopProtection() {
        WorkspaceAccess owner = fixtures.newWorkspace();
        UUID lead = fixtures.lead(owner, "Loop Kft.", Fixtures.nextPhone());
        RuleView rule = taskRule(owner, TriggerType.CALL_COMPLETED, List.of());

        engine.trigger(owner.workspaceId(), TriggerType.CALL_COMPLETED, "call:a", lead, callFacts(lead, true));
        engine.trigger(owner.workspaceId(), TriggerType.CALL_COMPLETED, "call:b", lead, callFacts(lead, true));

        RunView skipped = runs(owner, rule.id()).stream().filter(r -> r.status() == RunStatus.SKIPPED).findFirst().orElseThrow();
        assertThat(skipped.skipReason()).isEqualTo("LOOP_PROTECTION");
        awaitRun(owner, rule.id(), RunStatus.SUCCEEDED);
        assertThat(tasks.forLead(owner, lead)).hasSize(1);
    }

    @Test
    void failingRunIsRetriedThenFailsAndCanBeRetriedByHand() {
        WorkspaceAccess owner = fixtures.newWorkspace();
        RuleView rule = taskRule(owner, TriggerType.LEADS_ASSIGNED, List.of());
        // Several leads assigned at once: there is no single lead to create a task for.
        engine.trigger(owner.workspaceId(), TriggerType.LEADS_ASSIGNED, "bulk:1", null,
                new HashMap<>(Map.of("count", 3, "ownerId", owner.userId().toString())));

        RunView retrying = awaitRun(owner, rule.id(), RunStatus.RETRYING);
        assertThat(retrying.attempts()).isEqualTo(1);
        assertThat(retrying.error()).contains("no single lead");
        await().atMost(Duration.ofSeconds(15)).until(() -> {
            jdbc.sql("update automation_runs set next_attempt_at = now() where id = ? and status = 'RETRYING'").param(retrying.id()).update();
            engine.processDueRuns();
            return runs(owner, rule.id()).getFirst().status() == RunStatus.FAILED;
        });
        RunView failed = runs(owner, rule.id()).getFirst();
        assertThat(failed.attempts()).isEqualTo(3);
        assertThat(automations.get(owner, rule.id()).failureCount()).isEqualTo(1);

        automations.retry(owner, failed.id());
        assertThat(runs(owner, rule.id()).getFirst().status()).isIn(RunStatus.QUEUED, RunStatus.RUNNING, RunStatus.RETRYING);
    }

    @Test
    void domainEventsTriggerRules() {
        WorkspaceAccess owner = fixtures.newWorkspace();
        WorkspaceAccess rep = fixtures.addMember(owner, WorkspaceRole.SALES_REP);
        UUID lead = fixtures.lead(owner, "Event Kft.", Fixtures.nextPhone());
        RuleView rule = automations.create(owner, new SaveRule("Hot lead", null, true, TriggerType.LEADS_ASSIGNED, List.of(),
                List.of(new Action(ActionType.SET_LEAD_PRIORITY, Map.of("priority", "3")),
                        new Action(ActionType.CREATE_TASK, Map.of("title", "Intro call {{company}}", "assignee", "owner"))), null));

        leads.bulkUpdate(owner, new BulkUpdate(List.of(lead), BulkAction.ASSIGN, rep.userId(), null, null));

        awaitRun(owner, rule.id(), RunStatus.SUCCEEDED);
        assertThat(leads.details(owner.workspaceId(), lead).priority()).isEqualTo(3);
        assertThat(tasks.forLead(owner, lead)).singleElement()
                .satisfies(t -> assertThat(t.assignedTo()).isEqualTo(rep.userId()));
    }

    @Test
    void disabledRulesDoNotRunAndRulesAreValidated() {
        WorkspaceAccess owner = fixtures.newWorkspace();
        UUID lead = fixtures.lead(owner, "Off Kft.", Fixtures.nextPhone());
        RuleView rule = taskRule(owner, TriggerType.CALL_COMPLETED, List.of());
        automations.setEnabled(owner, rule.id(), false);
        engine.trigger(owner.workspaceId(), TriggerType.CALL_COMPLETED, "call:off", lead, callFacts(lead, true));
        assertThat(runs(owner, rule.id())).isEmpty();

        assertThatThrownBy(() -> automations.create(owner, new SaveRule("Bad", null, true, TriggerType.PROPOSAL_VIEWED,
                List.of(new Condition("outcomeCode", Operator.EQUALS, "X")),
                List.of(new Action(ActionType.NOTIFY, Map.of("message", "hi"))), null)))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> automations.create(owner, new SaveRule("Bad", null, true, TriggerType.CALL_COMPLETED, List.of(),
                List.of(new Action(ActionType.SET_LEAD_PRIORITY, Map.of("priority", "9"))), null)))
                .isInstanceOf(BadRequestException.class);

        assertThat(automations.test(owner, new TestRequest(TriggerType.CALL_COMPLETED,
                List.of(new Condition("outcomeCode", Operator.IN, "INTERESTED, MEETING")), Map.of("outcomeCode", "MEETING"))).matches())
                .isTrue();

        WorkspaceAccess rep = fixtures.addMember(owner, WorkspaceRole.SALES_REP);
        assertThatThrownBy(() -> taskRule(rep, TriggerType.CALL_COMPLETED, List.of()))
                .isInstanceOf(com.callforge.shared.ForbiddenException.class);
    }
}
