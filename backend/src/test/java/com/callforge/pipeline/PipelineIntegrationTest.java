package com.callforge.pipeline;

import com.callforge.calling.CallMode;
import com.callforge.calling.CallOutcomes;
import com.callforge.calling.CallingEngine;
import com.callforge.calling.CallingEngine.CompleteCall;
import com.callforge.calling.CallingEngine.NextLead;
import com.callforge.calling.CallingEngine.StartCall;
import com.callforge.campaign.CampaignView;
import com.callforge.lead.LeadStatus;
import com.callforge.lead.Leads;
import com.callforge.pipeline.DealCommands.CreateDeal;
import com.callforge.pipeline.DealCommands.MoveDeal;
import com.callforge.pipeline.DealCommands.SaveDeal;
import com.callforge.pipeline.DealCommands.SavePipeline;
import com.callforge.pipeline.DealCommands.SaveStage;
import com.callforge.pipeline.PipelineViews.DealView;
import com.callforge.pipeline.PipelineViews.PipelineView;
import com.callforge.pipeline.PipelineViews.StageView;
import com.callforge.shared.ConflictException;
import com.callforge.shared.ForbiddenException;
import com.callforge.shared.NotFoundException;
import com.callforge.support.Fixtures;
import com.callforge.support.IntegrationTest;
import com.callforge.workspace.WorkspaceAccess;
import com.callforge.workspace.WorkspaceRole;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

class PipelineIntegrationTest extends IntegrationTest {

    @Autowired Fixtures fixtures;
    @Autowired Pipelines pipelines;
    @Autowired Leads leads;
    @Autowired CallingEngine engine;
    @Autowired CallOutcomes outcomes;

    private static SaveDeal deal(String title, String value) {
        return new SaveDeal(title, new BigDecimal(value), null, null, null, null, null, null, null, null);
    }

    private StageView stage(PipelineView pipeline, StageKind kind) {
        return pipeline.stages().stream().filter(s -> s.kind() == kind).findFirst().orElseThrow();
    }

    @Test
    void newWorkspaceGetsADefaultPipeline() {
        WorkspaceAccess owner = fixtures.newWorkspace();
        List<PipelineView> list = pipelines.list(owner);
        assertThat(list).singleElement().satisfies(p -> {
            assertThat(p.isDefault()).isTrue();
            assertThat(p.stages()).extracting(StageView::kind)
                    .containsExactly(StageKind.OPEN, StageKind.OPEN, StageKind.OPEN, StageKind.WON, StageKind.LOST);
        });
    }

    @Test
    void movingADealToWonClosesItAndMarksTheLeadWon() {
        WorkspaceAccess owner = fixtures.newWorkspace();
        UUID lead = fixtures.lead(owner, "Alfa Kft.", Fixtures.nextPhone());
        PipelineView pipeline = pipelines.list(owner).getFirst();

        DealView created = pipelines.create(owner, new CreateDeal(lead, null, deal("Website", "250000")));
        assertThat(created.status()).isEqualTo(DealStatus.OPEN);
        assertThat(created.companyName()).isEqualTo("Alfa Kft.");
        assertThat(created.effectiveProbability()).isEqualTo(10);
        assertThat(created.ownerId()).isEqualTo(owner.userId());

        DealView won = pipelines.move(owner, created.id(), new MoveDeal(stage(pipeline, StageKind.WON).id(), null, null));
        assertThat(won.status()).isEqualTo(DealStatus.WON);
        assertThat(won.wonAt()).isNotNull();
        assertThat(leads.get(owner, lead).status()).isEqualTo(LeadStatus.WON);
        assertThat(pipelines.get(owner, created.id()).history()).hasSize(2);
        assertThat(pipelines.board(owner, pipeline.id(), null)).extracting(DealView::id).contains(created.id());
    }

    @Test
    void repsCannotEditOtherRepsDealsAndOtherWorkspacesSeeNothing() {
        WorkspaceAccess owner = fixtures.newWorkspace();
        WorkspaceAccess rep = fixtures.addMember(owner, WorkspaceRole.SALES_REP);
        UUID lead = fixtures.lead(owner, "Beta Bt.", Fixtures.nextPhone());
        DealView ownersDeal = pipelines.create(owner, new CreateDeal(lead, null, deal("Owner deal", "1000")));

        assertThatThrownBy(() -> pipelines.update(rep, ownersDeal.id(), deal("Hijack", "1")))
                .isInstanceOf(ForbiddenException.class);
        assertThat(pipelines.board(rep, ownersDeal.pipelineId(), null)).isEmpty();

        WorkspaceAccess stranger = fixtures.newWorkspace();
        assertThatThrownBy(() -> pipelines.get(stranger, ownersDeal.id())).isInstanceOf(NotFoundException.class);
    }

    @Test
    void stagesCanBeCustomizedButNotDeletedWhileTheyHoldDeals() {
        WorkspaceAccess owner = fixtures.newWorkspace();
        PipelineView pipeline = pipelines.list(owner).getFirst();
        UUID lead = fixtures.lead(owner, "Gamma Kft.", Fixtures.nextPhone());
        pipelines.create(owner, new CreateDeal(lead, null, deal("D", "1")));

        List<SaveStage> withoutFirst = pipeline.stages().stream().skip(1)
                .map(s -> new SaveStage(s.id(), s.name(), s.kind(), s.probability())).toList();
        assertThatThrownBy(() -> pipelines.update(owner, pipeline.id(), new SavePipeline("Sales", withoutFirst)))
                .isInstanceOf(ConflictException.class);

        List<SaveStage> renamed = new java.util.ArrayList<>(pipeline.stages().stream()
                .map(s -> new SaveStage(s.id(), s.name() + "!", s.kind(), s.probability())).toList());
        renamed.add(2, new SaveStage(null, "Demo", StageKind.OPEN, 40));
        PipelineView updated = pipelines.update(owner, pipeline.id(), new SavePipeline("Main", renamed));
        assertThat(updated.name()).isEqualTo("Main");
        assertThat(updated.stages()).extracting(StageView::name).element(2).isEqualTo("Demo");
        assertThat(updated.stages()).hasSize(6);
    }

    @Test
    void positiveCallOpensADealAndAWonCallClosesIt() {
        WorkspaceAccess owner = fixtures.newWorkspace();
        CampaignView campaign = fixtures.activeCampaign(owner, 3);
        UUID lead = fixtures.lead(owner, "Delta Kft.", Fixtures.nextPhone());
        engine.enqueue(owner, campaign.id(), List.of(lead), null);
        UUID session = engine.startSession(owner, campaign.id()).id();

        NextLead item = engine.next(owner, session).item();
        var call = engine.startCall(owner, new StartCall(lead, session, item.queueItemId(), item.dialPhone().e164(), CallMode.NATIVE));
        engine.completeCall(owner, call.id(), new CompleteCall(outcome(owner, "INTERESTED"), null, 60, null));

        await().atMost(Duration.ofSeconds(10)).until(() -> !pipelines.forLead(owner, lead).isEmpty());
        DealView opened = pipelines.forLead(owner, lead).getFirst();
        assertThat(opened.status()).isEqualTo(DealStatus.OPEN);
        assertThat(opened.campaignId()).isEqualTo(campaign.id());

        // Calling the lead again outside the queue and winning closes the same deal.
        var second = engine.startCall(owner, new StartCall(lead, session, null, item.dialPhone().e164(), CallMode.NATIVE));
        engine.completeCall(owner, second.id(), new CompleteCall(outcome(owner, "WON"), null, 120, null));
        await().atMost(Duration.ofSeconds(10))
                .until(() -> pipelines.forLead(owner, lead).getFirst().status() == DealStatus.WON);
        assertThat(pipelines.forLead(owner, lead)).hasSize(1);
    }

    private UUID outcome(WorkspaceAccess access, String code) {
        return outcomes.list(access).stream().filter(o -> o.code().equals(code)).findFirst().orElseThrow().id();
    }
}
