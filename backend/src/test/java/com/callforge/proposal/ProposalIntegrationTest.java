package com.callforge.proposal;

import com.callforge.lead.LeadStatus;
import com.callforge.lead.Leads;
import com.callforge.pipeline.DealStatus;
import com.callforge.pipeline.Pipelines;
import com.callforge.proposal.ProposalModel.Draft;
import com.callforge.proposal.ProposalModel.Item;
import com.callforge.proposal.ProposalViews.CreateProposal;
import com.callforge.proposal.ProposalViews.Decision;
import com.callforge.proposal.ProposalViews.ProposalDetails;
import com.callforge.proposal.ProposalViews.SaveProposal;
import com.callforge.shared.BadRequestException;
import com.callforge.shared.ConflictException;
import com.callforge.shared.NotFoundException;
import com.callforge.support.Fixtures;
import com.callforge.support.IntegrationTest;
import com.callforge.workspace.WorkspaceAccess;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

class ProposalIntegrationTest extends IntegrationTest {

    @Autowired Fixtures fixtures;
    @Autowired Proposals proposals;
    @Autowired Pipelines pipelines;
    @Autowired Leads leads;

    private static final ClientInfo CLIENT = new ClientInfo("203.0.113.5", "JUnit");

    private static Draft draft(String... prices) {
        List<Item> items = java.util.Arrays.stream(prices)
                .map(p -> new Item("Weboldal tervezése – ő/ű", null, BigDecimal.ONE, "db", new BigDecimal(p), BigDecimal.valueOf(27), null))
                .toList();
        return new Draft("Tisztelt Ügyfelünk!", items, null, "Fizetés 8 napon belül.", java.time.LocalDate.now().plusDays(10));
    }

    private static String token(ProposalDetails d) {
        return d.publicPath().substring("/p/".length());
    }

    @Test
    void fullLifecycleIsVersionBoundAndClosesTheDeal() throws Exception {
        WorkspaceAccess owner = fixtures.newWorkspace();
        UUID lead = fixtures.lead(owner, "Árvíztűrő Kft.", Fixtures.nextPhone());
        var deal = pipelines.create(owner, new com.callforge.pipeline.DealCommands.CreateDeal(lead, null,
                new com.callforge.pipeline.DealCommands.SaveDeal("Web", null, null, null, null, null, null, null, null, null)));

        ProposalDetails created = proposals.create(owner, new CreateProposal(lead, deal.id(), "Weboldal", null, null));
        assertThat(created.proposal().number()).matches("CF-\\d{4}-\\d{4}");
        assertThat(created.proposal().status()).isEqualTo(ProposalStatus.DRAFT);
        assertThatThrownBy(() -> proposals.send(owner, created.proposal().id())).isInstanceOf(BadRequestException.class);

        ProposalDetails edited = proposals.update(owner, created.proposal().id(),
                new SaveProposal("Weboldal", deal.id(), null, draft("100000"), created.version()));
        assertThat(edited.totals().gross()).isEqualByComparingTo("127000");
        String token = token(proposals.send(owner, created.proposal().id()));

        // Drafts are invisible to the customer until sent; the first view is recorded.
        var shown = proposals.view(token, CLIENT);
        assertThat(shown.snapshot().versionNo()).isEqualTo(1);
        assertThat(shown.snapshot().customer().name()).isEqualTo("Árvíztűrő Kft.");
        assertThat(proposals.get(owner, created.proposal().id()).proposal().status()).isEqualTo(ProposalStatus.VIEWED);

        // Revising and resending makes v1 unacceptable.
        ProposalDetails current = proposals.get(owner, created.proposal().id());
        proposals.update(owner, created.proposal().id(), new SaveProposal("Weboldal", deal.id(), null, draft("100000", "50000"), current.version()));
        proposals.send(owner, created.proposal().id());
        assertThatThrownBy(() -> proposals.decide(token, ProposalStatus.ACCEPTED, new Decision(1, "Kiss Péter", null), CLIENT))
                .isInstanceOf(ConflictException.class);

        var accepted = proposals.decide(token, ProposalStatus.ACCEPTED, new Decision(2, "Kiss Péter", "Rendben"), CLIENT);
        assertThat(accepted.status()).isEqualTo(ProposalStatus.ACCEPTED);
        assertThat(accepted.canDecide()).isFalse();
        assertThatThrownBy(() -> proposals.decide(token, ProposalStatus.REJECTED, new Decision(2, "X", null), CLIENT))
                .isInstanceOf(ConflictException.class);
        ProposalDetails after = proposals.get(owner, created.proposal().id());
        assertThatThrownBy(() -> proposals.update(owner, created.proposal().id(),
                new SaveProposal("Changed", deal.id(), null, draft("1"), after.version())))
                .isInstanceOf(ConflictException.class);
        assertThat(after.events()).extracting(ProposalViews.ProposalEventView::type)
                .contains("CREATED", "SENT", "VIEWED", "ACCEPTED");

        // The accepted version is still exactly what was signed.
        assertThat(proposals.view(token, CLIENT).snapshot().totals().net()).isEqualByComparingTo("150000");

        await().atMost(Duration.ofSeconds(10)).until(() -> pipelines.byId(owner.workspaceId(), deal.id()).status() == DealStatus.WON);
        assertThat(pipelines.byId(owner.workspaceId(), deal.id()).value()).isEqualByComparingTo("150000");
        assertThat(leads.get(owner, lead).status()).isEqualTo(LeadStatus.WON);

        // The PDF embeds a font with Hungarian accents.
        byte[] pdf = proposals.publicPdf(token);
        try (var doc = Loader.loadPDF(pdf)) {
            String text = new PDFTextStripper().getText(doc);
            assertThat(text).contains("Árajánlat").contains("Árvíztűrő Kft.").contains("ő/ű");
        }
    }

    @Test
    void numbersIncreaseAndOtherWorkspacesCannotReachProposals() {
        WorkspaceAccess owner = fixtures.newWorkspace();
        UUID lead = fixtures.lead(owner, "Szám Kft.", Fixtures.nextPhone());
        String first = proposals.create(owner, new CreateProposal(lead, null, "A", null, draft("1"))).proposal().number();
        ProposalDetails second = proposals.create(owner, new CreateProposal(lead, null, "B", null, draft("1")));
        assertThat(Integer.parseInt(second.proposal().number().substring(8))).isEqualTo(Integer.parseInt(first.substring(8)) + 1);

        WorkspaceAccess stranger = fixtures.newWorkspace();
        assertThatThrownBy(() -> proposals.get(stranger, second.proposal().id())).isInstanceOf(NotFoundException.class);
        // An unsent proposal has no public page yet, and garbage tokens are not found.
        assertThatThrownBy(() -> proposals.view(token(second), CLIENT)).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> proposals.view("nope", CLIENT)).isInstanceOf(NotFoundException.class);
    }

    @Test
    void rejectionAllowsARevisedOffer() {
        WorkspaceAccess owner = fixtures.newWorkspace();
        UUID lead = fixtures.lead(owner, "Nem Kft.", Fixtures.nextPhone());
        ProposalDetails p = proposals.create(owner, new CreateProposal(lead, null, "Offer", null, draft("1000")));
        String token = token(proposals.send(owner, p.proposal().id()));
        assertThat(proposals.decide(token, ProposalStatus.REJECTED, new Decision(1, "Ügyfél", "Drága"), CLIENT).status())
                .isEqualTo(ProposalStatus.REJECTED);
        ProposalDetails current = proposals.get(owner, p.proposal().id());
        assertThat(current.decisionNote()).isEqualTo("Drága");
        proposals.update(owner, p.proposal().id(), new SaveProposal("Offer", null, null, draft("800"), current.version()));
        assertThat(proposals.send(owner, p.proposal().id()).proposal().status()).isEqualTo(ProposalStatus.SENT);
        assertThat(proposals.view(token, CLIENT).canDecide()).isTrue();
    }
}
