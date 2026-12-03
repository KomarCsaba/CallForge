package com.callforge.calling;

import com.callforge.calling.CallingEngine.CompleteCall;
import com.callforge.calling.CallingEngine.NextLead;
import com.callforge.calling.CallingEngine.StartCall;
import com.callforge.campaign.CampaignView;
import com.callforge.followup.Tasks;
import com.callforge.lead.LeadStatus;
import com.callforge.lead.Leads;
import com.callforge.shared.ConflictException;
import com.callforge.support.Fixtures;
import com.callforge.support.IntegrationTest;
import com.callforge.workspace.WorkspaceAccess;
import com.callforge.workspace.WorkspaceRole;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

class CallingEngineIntegrationTest extends IntegrationTest {

    @Autowired Fixtures fixtures;
    @Autowired CallingEngine engine;
    @Autowired CallOutcomes outcomes;
    @Autowired Leads leads;
    @Autowired Tasks tasks;
    @Autowired JdbcClient jdbc;

    private UUID outcome(WorkspaceAccess access, String code) {
        return outcomes.list(access).stream().filter(o -> o.code().equals(code)).findFirst().orElseThrow().id();
    }

    private UUID callAndComplete(WorkspaceAccess access, UUID sessionId, NextLead item, String outcomeCode, Instant callbackAt) {
        var call = engine.startCall(access, new StartCall(item.lead().id(), sessionId, item.queueItemId(),
                item.dialPhone().e164(), CallMode.NATIVE));
        engine.completeCall(access, call.id(), new CompleteCall(outcome(access, outcomeCode), "note", 42, callbackAt));
        return call.id();
    }

    private String queueStatus(UUID queueItemId) {
        return jdbc.sql("select status from call_queue_items where id = ?").param(queueItemId).query(String.class).single();
    }

    @Test
    void concurrentRepsNeverReceiveTheSameLead() throws Exception {
        WorkspaceAccess owner = fixtures.newWorkspace();
        List<WorkspaceAccess> reps = new ArrayList<>(List.of(owner));
        for (int i = 0; i < 5; i++) reps.add(fixtures.addMember(owner, WorkspaceRole.SALES_REP));
        CampaignView campaign = fixtures.activeCampaign(owner, 3);
        List<UUID> leadIds = new ArrayList<>();
        for (int i = 0; i < 60; i++) leadIds.add(fixtures.lead(owner, "Company " + i, Fixtures.nextPhone()));
        engine.enqueue(owner, campaign.id(), leadIds, null);

        Set<UUID> claimed = ConcurrentHashMap.newKeySet();
        List<UUID> duplicates = Collections.synchronizedList(new ArrayList<>());
        CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newFixedThreadPool(reps.size())) {
            List<Future<?>> futures = new ArrayList<>();
            for (WorkspaceAccess rep : reps) {
                futures.add(pool.submit(() -> {
                    UUID session = engine.startSession(rep, campaign.id()).id();
                    start.await();
                    while (true) {
                        NextLead item = engine.next(rep, session).item();
                        if (item == null) return null;
                        if (!claimed.add(item.lead().id())) duplicates.add(item.lead().id());
                        callAndComplete(rep, session, item, "NOT_INTERESTED", null);
                    }
                }));
            }
            start.countDown();
            for (Future<?> f : futures) f.get();
        }
        assertThat(duplicates).isEmpty();
        assertThat(claimed).containsExactlyInAnyOrderElementsOf(leadIds);
    }

    @Test
    void nextResumesTheLeadAlreadyHeldAndSkipReleasesIt() {
        WorkspaceAccess owner = fixtures.newWorkspace();
        CampaignView campaign = fixtures.activeCampaign(owner, 3);
        UUID a = fixtures.lead(owner, "A", Fixtures.nextPhone());
        UUID b = fixtures.lead(owner, "B", Fixtures.nextPhone());
        engine.enqueue(owner, campaign.id(), List.of(a, b), null);
        UUID session = engine.startSession(owner, campaign.id()).id();

        NextLead first = engine.next(owner, session).item();
        assertThat(engine.next(owner, session).item().queueItemId()).isEqualTo(first.queueItemId());

        engine.skip(owner, session, first.queueItemId());
        NextLead second = engine.next(owner, session).item();
        assertThat(second.lead().id()).isNotEqualTo(first.lead().id());
    }

    @Test
    void unansweredCallsAreRetriedUntilTheAttemptLimit() {
        WorkspaceAccess owner = fixtures.newWorkspace();
        CampaignView campaign = fixtures.activeCampaign(owner, 2);
        UUID lead = fixtures.lead(owner, "Retry Kft.", Fixtures.nextPhone());
        engine.enqueue(owner, campaign.id(), List.of(lead), null);
        UUID session = engine.startSession(owner, campaign.id()).id();

        NextLead item = engine.next(owner, session).item();
        callAndComplete(owner, session, item, "NO_ANSWER", null);
        assertThat(queueStatus(item.queueItemId())).isEqualTo("PENDING");
        Instant retryAt = jdbc.sql("select next_attempt_at from call_queue_items where id = ?")
                .param(item.queueItemId()).query(java.sql.Timestamp.class).single().toInstant();
        assertThat(retryAt).isAfter(Instant.now().plus(Duration.ofDays(1)));
        assertThat(engine.next(owner, session).item()).as("not callable before the retry time").isNull();
        assertThat(leads.details(owner.workspaceId(), lead).status()).isEqualTo(LeadStatus.ATTEMPTED);

        jdbc.sql("update call_queue_items set next_attempt_at = now() - interval '1 minute' where id = ?")
                .param(item.queueItemId()).update();
        NextLead again = engine.next(owner, session).item();
        assertThat(again.attempts()).isEqualTo(1);
        callAndComplete(owner, session, again, "NO_ANSWER", null);
        assertThat(queueStatus(item.queueItemId())).isEqualTo("EXHAUSTED");
    }

    @Test
    void doNotCallSuppressesTheNumberAndTheLead() {
        WorkspaceAccess owner = fixtures.newWorkspace();
        CampaignView campaign = fixtures.activeCampaign(owner, 3);
        String phone = Fixtures.nextPhone();
        UUID lead = fixtures.lead(owner, "Opt-out Kft.", phone);
        engine.enqueue(owner, campaign.id(), List.of(lead), null);
        UUID session = engine.startSession(owner, campaign.id()).id();

        callAndComplete(owner, session, engine.next(owner, session).item(), "DO_NOT_CALL", null);

        var details = leads.details(owner.workspaceId(), lead);
        assertThat(details.doNotContact()).isTrue();
        assertThat(details.status()).isEqualTo(LeadStatus.DISQUALIFIED);
        assertThat(details.phones().getFirst().suppressed()).isTrue();
        assertThatThrownBy(() -> engine.startCall(owner, new StartCall(lead, null, null, phone, CallMode.NATIVE)))
                .isInstanceOf(ConflictException.class);
    }

    @Test
    void callbackOutcomeCreatesATaskAndReservesTheLeadForTheRep() {
        WorkspaceAccess owner = fixtures.newWorkspace();
        WorkspaceAccess rep = fixtures.addMember(owner, WorkspaceRole.SALES_REP);
        CampaignView campaign = fixtures.activeCampaign(owner, 1);
        UUID lead = fixtures.lead(owner, "Callback Kft.", Fixtures.nextPhone());
        engine.enqueue(owner, campaign.id(), List.of(lead), null);
        UUID session = engine.startSession(rep, campaign.id()).id();
        Instant callbackAt = Instant.now().plus(2, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);

        NextLead item = engine.next(rep, session).item();
        UUID callId = callAndComplete(rep, session, item, "CALLBACK", callbackAt);

        // Attempt limit is 1, but an explicitly requested callback is still honoured, for this rep only.
        assertThat(queueStatus(item.queueItemId())).isEqualTo("PENDING");
        UUID assigned = jdbc.sql("select assigned_to from call_queue_items where id = ?")
                .param(item.queueItemId()).query(UUID.class).single();
        assertThat(assigned).isEqualTo(rep.userId());

        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
            var upcoming = tasks.upcoming(rep, 7);
            assertThat(upcoming.later()).anySatisfy(t -> {
                assertThat(t.sourceCallId()).isEqualTo(callId);
                assertThat(t.dueAt()).isEqualTo(callbackAt);
                assertThat(t.title()).isEqualTo("Callback Kft.");
            });
        });
    }

    @Test
    void completingACallIsIdempotentForTheSameOutcome() {
        WorkspaceAccess owner = fixtures.newWorkspace();
        CampaignView campaign = fixtures.activeCampaign(owner, 3);
        UUID lead = fixtures.lead(owner, "Idem Kft.", Fixtures.nextPhone());
        engine.enqueue(owner, campaign.id(), List.of(lead), null);
        UUID session = engine.startSession(owner, campaign.id()).id();
        NextLead item = engine.next(owner, session).item();
        var call = engine.startCall(owner, new StartCall(lead, session, item.queueItemId(), item.dialPhone().e164(), CallMode.NATIVE));
        UUID interested = outcome(owner, "INTERESTED");

        engine.completeCall(owner, call.id(), new CompleteCall(interested, null, 30, null));
        engine.completeCall(owner, call.id(), new CompleteCall(interested, null, 30, null));
        assertThatThrownBy(() -> engine.completeCall(owner, call.id(),
                new CompleteCall(outcome(owner, "WON"), null, 30, null))).isInstanceOf(ConflictException.class);

        Integer attempts = jdbc.sql("select attempts from call_queue_items where id = ?")
                .param(item.queueItemId()).query(Integer.class).single();
        assertThat(attempts).isEqualTo(1);
    }
}
