package com.callforge.script;

import com.callforge.calling.CallMode;
import com.callforge.calling.CallOutcomes;
import com.callforge.calling.CallingEngine;
import com.callforge.calling.CallingEngine.CompleteCall;
import com.callforge.calling.CallingEngine.StartCall;
import com.callforge.campaign.CampaignView;
import com.callforge.script.ScriptContent.Response;
import com.callforge.script.ScriptContent.Step;
import com.callforge.script.ScriptViews.SaveObjection;
import com.callforge.script.ScriptViews.SaveScript;
import com.callforge.script.ScriptViews.ScriptDetails;
import com.callforge.shared.BadRequestException;
import com.callforge.shared.ConflictException;
import com.callforge.shared.ForbiddenException;
import com.callforge.shared.NotFoundException;
import com.callforge.support.Fixtures;
import com.callforge.support.IntegrationTest;
import com.callforge.workspace.WorkspaceAccess;
import com.callforge.workspace.WorkspaceRole;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

class ScriptIntegrationTest extends IntegrationTest {

    @Autowired Fixtures fixtures;
    @Autowired Scripts scripts;
    @Autowired CallingEngine engine;
    @Autowired CallOutcomes outcomes;

    private static ScriptContent twoSteps(String greeting) {
        return new ScriptContent("a", List.of(
                new Step("a", "Hello", greeting + " {{company}}", List.of(new Response("Yes", "b"), new Response("No", null))),
                new Step("b", "Pitch", "Our offer: {{offer}}", List.of())));
    }

    @Test
    void newWorkspacesGetAStarterScriptAndObjections() {
        WorkspaceAccess owner = fixtures.newWorkspace();
        assertThat(scripts.list(owner)).singleElement().satisfies(s -> assertThat(s.currentVersion()).isEqualTo(1));
        ScriptDetails details = scripts.get(owner, scripts.list(owner).getFirst().id());
        assertThat(details.content().steps()).hasSizeGreaterThan(3);
        assertThat(scripts.objections(owner)).hasSizeGreaterThanOrEqualTo(4);
    }

    @Test
    void editingCreatesImmutableVersions() {
        WorkspaceAccess owner = fixtures.newWorkspace();
        ScriptDetails created = scripts.create(owner, new SaveScript("Pitch", null, twoSteps("Hi"), "first", null));
        ScriptDetails updated = scripts.update(owner, created.script().id(),
                new SaveScript("Pitch v2", "desc", twoSteps("Good morning"), "friendlier", created.version()));

        assertThat(updated.script().currentVersion()).isEqualTo(2);
        assertThat(updated.versions()).extracting(ScriptViews.VersionSummary::versionNo).containsExactly(2, 1);
        assertThat(scripts.version(owner, created.script().id(), 1).content().steps().getFirst().body()).isEqualTo("Hi {{company}}");
        assertThat(updated.content().steps().getFirst().body()).isEqualTo("Good morning {{company}}");

        // A stale editor cannot overwrite the newer version.
        assertThatThrownBy(() -> scripts.update(owner, created.script().id(),
                new SaveScript("Stale", null, twoSteps("x"), null, created.version())))
                .isInstanceOf(ConflictException.class);
    }

    @Test
    void brokenGraphsAreRejected() {
        WorkspaceAccess owner = fixtures.newWorkspace();
        ScriptContent danglingLink = new ScriptContent("a", List.of(
                new Step("a", "Hello", "", List.of(new Response("Yes", "missing")))));
        assertThatThrownBy(() -> scripts.create(owner, new SaveScript("Bad", null, danglingLink, null, null)))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("missing");
        ScriptContent badStart = new ScriptContent("zzz", twoSteps("x").steps());
        assertThatThrownBy(() -> scripts.create(owner, new SaveScript("Bad", null, badStart, null, null)))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void campaignScriptIsServedToCallersAndCallsAreCountedPerVersion() {
        WorkspaceAccess owner = fixtures.newWorkspace();
        WorkspaceAccess rep = fixtures.addMember(owner, WorkspaceRole.SALES_REP);
        CampaignView campaign = fixtures.activeCampaign(owner, 3);
        UUID scriptId = scripts.create(owner, new SaveScript("Pitch", null, twoSteps("Hi"), null, null)).script().id();

        assertThat(scripts.forCampaign(rep, campaign.id())).isEmpty();
        assertThatThrownBy(() -> scripts.assign(rep, campaign.id(), scriptId)).isInstanceOf(ForbiddenException.class);
        scripts.assign(owner, campaign.id(), scriptId);
        assertThat(scripts.forCampaign(rep, campaign.id())).hasValueSatisfying(s -> {
            assertThat(s.scriptId()).isEqualTo(scriptId);
            assertThat(s.versionNo()).isEqualTo(1);
        });

        UUID lead = fixtures.lead(owner, "Script Kft.", Fixtures.nextPhone());
        engine.enqueue(owner, campaign.id(), List.of(lead), null);
        UUID session = engine.startSession(rep, campaign.id()).id();
        var item = engine.next(rep, session).item();
        var call = engine.startCall(rep, new StartCall(lead, session, item.queueItemId(), item.dialPhone().e164(), CallMode.NATIVE));
        UUID interested = outcomes.list(rep).stream().filter(o -> o.code().equals("INTERESTED")).findFirst().orElseThrow().id();
        engine.completeCall(rep, call.id(), new CompleteCall(interested, null, 30, null));

        await().atMost(Duration.ofSeconds(10)).until(() -> !scripts.stats(owner, scriptId).isEmpty());
        assertThat(scripts.stats(owner, scriptId)).singleElement().satisfies(s -> {
            assertThat(s.versionNo()).isEqualTo(1);
            assertThat(s.calls()).isEqualTo(1);
            assertThat(s.positiveRate()).isEqualTo(1.0);
        });

        WorkspaceAccess stranger = fixtures.newWorkspace();
        assertThatThrownBy(() -> scripts.get(stranger, scriptId)).isInstanceOf(NotFoundException.class);
    }

    @Test
    void objectionsCanBeManaged() {
        WorkspaceAccess owner = fixtures.newWorkspace();
        var created = scripts.createObjection(owner, new SaveObjection("Too pricey", "Look at ROI", "Price", 1));
        scripts.updateObjection(owner, created.id(), new SaveObjection("Too expensive", "Look at ROI", "Price", 1));
        assertThat(scripts.objections(owner)).extracting(ScriptViews.ObjectionView::objection).contains("Too expensive");
        scripts.deleteObjection(owner, created.id());
        assertThat(scripts.objections(owner)).extracting(ScriptViews.ObjectionView::id).doesNotContain(created.id());
    }
}
