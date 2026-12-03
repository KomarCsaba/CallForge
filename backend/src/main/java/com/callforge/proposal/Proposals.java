package com.callforge.proposal;

import com.callforge.platform.Feature;
import com.callforge.platform.FeatureFlags;

import com.callforge.lead.LeadViews.ContactView;
import com.callforge.lead.LeadViews.LeadDetails;
import com.callforge.lead.Leads;
import com.callforge.pipeline.Pipelines;
import com.callforge.proposal.ProposalModel.Draft;
import com.callforge.proposal.ProposalModel.Party;
import com.callforge.proposal.ProposalModel.Snapshot;
import com.callforge.proposal.ProposalModel.Totals;
import com.callforge.proposal.ProposalViews.BrandingView;
import com.callforge.proposal.ProposalViews.CreateProposal;
import com.callforge.proposal.ProposalViews.Decision;
import com.callforge.proposal.ProposalViews.ProposalDetails;
import com.callforge.proposal.ProposalViews.ProposalSummary;
import com.callforge.proposal.ProposalViews.PublicProposal;
import com.callforge.proposal.ProposalViews.SaveProposal;
import com.callforge.proposal.ProposalViews.ProposalVersionView;
import com.callforge.shared.BadRequestException;
import com.callforge.shared.ConflictException;
import com.callforge.shared.ForbiddenException;
import com.callforge.shared.NotFoundException;
import com.callforge.workspace.Permission;
import com.callforge.workspace.WorkspaceAccess;
import org.jspecify.annotations.Nullable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.security.SecureRandom;
import java.time.Instant;
import java.time.LocalDate;
import java.time.Year;
import java.time.ZoneId;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/** Public API of the proposal module. */
@Service
@Transactional(readOnly = true)
public class Proposals {

    private static final SecureRandom RANDOM = new SecureRandom();

    private final ProposalRepository proposals;
    private final ProposalVersionRepository versions;
    private final ProposalEventRepository events;
    private final BrandingRepository branding;
    private final Leads leads;
    private final Pipelines pipelines;
    private final ProposalPdf pdf;
    private final JdbcClient jdbc;
    private final JsonMapper json;
    private final ApplicationEventPublisher publisher;
    private final FeatureFlags features;

    Proposals(ProposalRepository proposals, ProposalVersionRepository versions, ProposalEventRepository events,
              BrandingRepository branding, Leads leads, Pipelines pipelines, ProposalPdf pdf, JdbcClient jdbc,
              JsonMapper json, ApplicationEventPublisher publisher, FeatureFlags features) {
        this.features = features;
        this.proposals = proposals;
        this.versions = versions;
        this.events = events;
        this.branding = branding;
        this.leads = leads;
        this.pipelines = pipelines;
        this.pdf = pdf;
        this.jdbc = jdbc;
        this.json = json;
        this.publisher = publisher;
    }

    // ------------------------------------------------------------------ workspace side

    public List<ProposalSummary> list(WorkspaceAccess access, @Nullable ProposalStatus status, @Nullable UUID leadId) {
        access.require(Permission.VIEW_DATA);
        List<Proposal> found = leadId != null
                ? proposals.findByWorkspaceIdAndLeadIdOrderByCreatedAtDesc(access.workspaceId(), leadId)
                : proposals.search(access.workspaceId(), status,
                        access.can(Permission.VIEW_TEAM_STATS) || access.can(Permission.MANAGE_ALL_LEADS) ? null : access.userId());
        return summaries(access.workspaceId(), found);
    }

    public ProposalDetails get(WorkspaceAccess access, UUID id) {
        access.require(Permission.VIEW_DATA);
        return details(load(access.workspaceId(), id));
    }

    @Transactional
    public ProposalDetails create(WorkspaceAccess access, CreateProposal cmd) {
        access.require(Permission.MANAGE_OWN_LEADS);
        features.require(access.workspaceId(), Feature.PROPOSALS);
        if (!leads.exists(access.workspaceId(), cmd.leadId())) throw new NotFoundException("Lead", cmd.leadId());
        validateDeal(access, cmd.dealId(), cmd.leadId());
        BrandingView brand = branding(access.workspaceId());
        Draft draft = cmd.draft() != null ? cmd.draft() : new Draft(null, List.of(), null, brand.defaultTerms(),
                LocalDate.now(ZoneId.of(access.timezone())).plusDays(30));
        String locale = workspaceLocale(access);
        Proposal proposal = new Proposal(access.workspaceId(), nextNumber(access.workspaceId()), cmd.leadId(),
                cmd.currency() != null ? cmd.currency() : access.currency(), locale, newToken(), access.userId());
        Totals totals = ProposalModel.compute(draft);
        proposal.edit(cmd.title(), cmd.dealId(), null, json.writeValueAsString(draft), totals.net(), totals.gross());
        proposals.save(proposal);
        events.save(new ProposalEvent(proposal, ProposalEvent.Type.CREATED, null, access.userId(), null, null));
        return details(proposal);
    }

    @Transactional
    public ProposalDetails update(WorkspaceAccess access, UUID id, SaveProposal cmd) {
        Proposal proposal = loadEditable(access, id);
        if (proposal.getStatus() == ProposalStatus.ACCEPTED) {
            throw new ConflictException("An accepted proposal cannot be changed; create a new one");
        }
        if (cmd.version() != null && cmd.version() != proposal.getVersion()) {
            throw new ConflictException("The proposal was changed by someone else; reload it first");
        }
        validateDeal(access, cmd.dealId(), proposal.getLeadId());
        Totals totals = ProposalModel.compute(cmd.draft());
        proposal.edit(cmd.title(), cmd.dealId(), cmd.currency(), json.writeValueAsString(cmd.draft()), totals.net(), totals.gross());
        proposals.flush();
        return details(proposal);
    }

    /** Freezes the current draft as the next version and makes it the one the customer sees. */
    @Transactional
    public ProposalDetails send(WorkspaceAccess access, UUID id) {
        Proposal proposal = loadEditable(access, id);
        if (proposal.getStatus() == ProposalStatus.ACCEPTED) throw new ConflictException("The proposal is already accepted");
        Draft draft = draft(proposal);
        if (draft.items().isEmpty()) throw new BadRequestException("Add at least one item before sending");
        int versionNo = proposal.markSent();
        Snapshot snapshot = snapshot(proposal, draft, versionNo);
        versions.save(new ProposalVersion(proposal.getId(), proposal.getWorkspaceId(), versionNo, json.writeValueAsString(snapshot),
                snapshot.totals().net(), snapshot.totals().gross(), access.userId()));
        events.save(new ProposalEvent(proposal, ProposalEvent.Type.SENT, versionNo, access.userId(), null, null));
        return details(proposal);
    }

    public byte[] pdf(WorkspaceAccess access, UUID id, @Nullable Integer versionNo) {
        access.require(Permission.VIEW_DATA);
        Proposal proposal = load(access.workspaceId(), id);
        if (versionNo == null) return pdf.render(snapshot(proposal, draft(proposal), proposal.getCurrentVersion() + 1));
        return pdf.render(version(proposal, versionNo));
    }

    public BrandingView branding(WorkspaceAccess access) {
        access.require(Permission.VIEW_DATA);
        return branding(access.workspaceId());
    }

    @Transactional
    public BrandingView saveBranding(WorkspaceAccess access, BrandingView view) {
        access.require(Permission.MANAGE_WORKSPACE);
        Branding b = branding.findById(access.workspaceId()).orElseGet(() -> new Branding(access.workspaceId()));
        b.apply(view);
        return branding.save(b).toView();
    }

    // ------------------------------------------------------------------ customer side (public link)

    @Transactional
    public PublicProposal view(String token, ClientInfo client) {
        Proposal proposal = byToken(token);
        if (proposal.markViewed()) {
            events.save(new ProposalEvent(proposal, ProposalEvent.Type.VIEWED, proposal.getCurrentVersion(), null, null, client));
            publisher.publishEvent(activity(proposal));
        }
        return publicView(proposal);
    }

    public byte[] publicPdf(String token) {
        Proposal proposal = byToken(token);
        return pdf.render(version(proposal, proposal.getCurrentVersion()));
    }

    /**
     * Records the customer's decision on exactly the version they were shown; a stale page (the
     * proposal was revised meanwhile) or an expired offer is refused.
     */
    @Transactional
    public PublicProposal decide(String token, ProposalStatus decision, Decision cmd, ClientInfo client) {
        Proposal proposal = byToken(token);
        PublicProposal current = publicView(proposal);
        if (!current.canDecide()) throw new ConflictException("This proposal can no longer be accepted or rejected");
        if (cmd.versionNo() != proposal.getCurrentVersion()) {
            throw new ConflictException("The proposal has been updated; please review the latest version");
        }
        proposal.decide(decision, cmd.versionNo(), cmd.name().trim(), cmd.note());
        events.save(new ProposalEvent(proposal, decision == ProposalStatus.ACCEPTED ? ProposalEvent.Type.ACCEPTED
                : ProposalEvent.Type.REJECTED, cmd.versionNo(), null, cmd.name().trim(), client));
        if (decision == ProposalStatus.ACCEPTED) {
            ProposalVersion accepted = versions.findByProposalIdAndVersionNo(proposal.getId(), cmd.versionNo()).orElseThrow();
            publisher.publishEvent(new ProposalAccepted(proposal.getWorkspaceId(), proposal.getId(), proposal.getNumber(),
                    proposal.getLeadId(), proposal.getDealId(), proposal.getOwnerId(), cmd.versionNo(), accepted.getNetTotal(),
                    proposal.getCurrency()));
        }
        publisher.publishEvent(activity(proposal));
        return publicView(proposal);
    }

    /** An accepted proposal closes its deal as won with the accepted net value. */
    @ApplicationModuleListener
    void on(ProposalAccepted event) {
        if (event.dealId() != null) {
            pipelines.closeWon(event.workspaceId(), event.dealId(), event.netTotal(), event.ownerId());
        }
    }

    // ------------------------------------------------------------------ helpers

    private PublicProposal publicView(Proposal proposal) {
        if (proposal.getCurrentVersion() == 0) throw new NotFoundException("Proposal", proposal.getNumber());
        Snapshot snapshot = version(proposal, proposal.getCurrentVersion());
        boolean expired = snapshot.validUntil() != null && snapshot.validUntil().isBefore(LocalDate.now());
        boolean open = proposal.getStatus() == ProposalStatus.SENT || proposal.getStatus() == ProposalStatus.VIEWED;
        return new PublicProposal(snapshot, proposal.getStatus(), expired, open && !expired,
                proposal.getDecidedVersion(), proposal.getDecisionName(), proposal.getDecidedAt());
    }

    private Snapshot snapshot(Proposal proposal, Draft draft, int versionNo) {
        BrandingView b = branding(proposal.getWorkspaceId());
        LeadDetails lead = leads.details(proposal.getWorkspaceId(), proposal.getLeadId());
        ContactView contact = lead.contacts().stream().filter(c -> c.id().equals(lead.primaryContactId())).findFirst()
                .orElse(lead.contacts().isEmpty() ? null : lead.contacts().getFirst());
        String address = joinNonBlank(lead.company().addressLine(), lead.company().city(), lead.company().country());
        Party customer = new Party(lead.company().name(), address, null, contact != null ? contact.email() : null,
                lead.bestPhone() != null ? lead.bestPhone().display() : null, lead.company().website(),
                contact != null ? contact.fullName() : null);
        Party issuer = new Party(b.companyName(), b.address(), b.taxNumber(), b.email(), b.phone(), b.website(), null);
        return new Snapshot(proposal.getNumber(), proposal.getTitle(), versionNo, Instant.now(), draft.validUntil(),
                proposal.getCurrency(), proposal.getLocale(), issuer, customer, draft.intro(), ProposalModel.compute(draft),
                draft.terms(), b.accentColor(), b.footerText());
    }

    private Snapshot version(Proposal proposal, int versionNo) {
        ProposalVersion v = versions.findByProposalIdAndVersionNo(proposal.getId(), versionNo)
                .orElseThrow(() -> new NotFoundException("Proposal version", versionNo));
        return json.readValue(v.getSnapshot(), Snapshot.class);
    }

    private ProposalDetails details(Proposal p) {
        Draft draft = draft(p);
        return new ProposalDetails(summaries(p.getWorkspaceId(), List.of(p)).getFirst(), draft, ProposalModel.compute(draft),
                "/p/" + p.getPublicToken(),
                versions.findByProposalIdOrderByVersionNoDesc(p.getId()).stream()
                        .map(v -> new ProposalVersionView(v.getVersionNo(), v.getNetTotal(), v.getGrossTotal(), v.getCreatedBy(), v.getCreatedAt()))
                        .toList(),
                events.findByProposalIdOrderByCreatedAtDesc(p.getId()).stream().map(ProposalEvent::toView).toList(),
                p.getDecidedVersion(), p.getDecisionName(), p.getDecisionNote(), p.getVersion());
    }

    private List<ProposalSummary> summaries(UUID workspaceId, List<Proposal> list) {
        Map<UUID, String> names = leads.companyNames(workspaceId, list.stream().map(Proposal::getLeadId).collect(Collectors.toSet()));
        return list.stream().map(p -> new ProposalSummary(p.getId(), p.getNumber(), p.getTitle(), p.getStatus(), p.getLeadId(),
                names.getOrDefault(p.getLeadId(), "?"), p.getDealId(), p.getOwnerId(), p.getCurrency(), p.getNetTotal(),
                p.getGrossTotal(), p.getCurrentVersion(), p.getSentAt(), p.getViewedAt(), p.getDecidedAt(), p.getCreatedAt(),
                p.getUpdatedAt())).toList();
    }

    private Draft draft(Proposal p) {
        return json.readValue(p.getDraft(), Draft.class);
    }

    private BrandingView branding(UUID workspaceId) {
        return branding.findById(workspaceId).map(Branding::toView)
                .orElseGet(() -> new Branding(workspaceId).toView());
    }

    private ProposalActivity activity(Proposal p) {
        return new ProposalActivity(p.getWorkspaceId(), p.getId(), p.getNumber(), p.getTitle(), p.getOwnerId(), p.getStatus(),
                p.getLeadId(), p.getDealId());
    }

    private void validateDeal(WorkspaceAccess access, @Nullable UUID dealId, UUID leadId) {
        if (dealId == null) return;
        if (!pipelines.byId(access.workspaceId(), dealId).leadId().equals(leadId)) {
            throw new BadRequestException("The deal belongs to another lead");
        }
    }

    /** Per workspace and year: CF-2026-0001, CF-2026-0002, … (row-locked upsert, so no gaps or duplicates). */
    private String nextNumber(UUID workspaceId) {
        int year = Year.now().getValue();
        int n = jdbc.sql("""
                        insert into proposal_numbers (workspace_id, year, last_number) values (?, ?, 1)
                        on conflict (workspace_id, year) do update set last_number = proposal_numbers.last_number + 1
                        returning last_number
                        """)
                .params(workspaceId, year).query(Integer.class).single();
        return "CF-%d-%04d".formatted(year, n);
    }

    private static String newToken() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private String workspaceLocale(WorkspaceAccess access) {
        return "Europe/Budapest".equals(access.timezone()) || "HU".equals(access.defaultRegion()) ? "hu" : "en";
    }

    private static String joinNonBlank(String... parts) {
        return java.util.Arrays.stream(parts).filter(s -> s != null && !s.isBlank()).collect(Collectors.joining(", "));
    }

    private Proposal byToken(String token) {
        if (token == null || token.length() < 20 || token.length() > 100) throw new NotFoundException("Proposal", "link");
        return proposals.findByPublicToken(token).orElseThrow(() -> new NotFoundException("Proposal", "link"));
    }

    private Proposal load(UUID workspaceId, UUID id) {
        return proposals.findByIdAndWorkspaceId(id, workspaceId).orElseThrow(() -> new NotFoundException("Proposal", id));
    }

    private Proposal loadEditable(WorkspaceAccess access, UUID id) {
        access.require(Permission.MANAGE_OWN_LEADS);
        Proposal p = load(access.workspaceId(), id);
        if (!access.can(Permission.MANAGE_ALL_LEADS) && p.getOwnerId() != null && !p.getOwnerId().equals(access.userId())) {
            throw new ForbiddenException("This proposal belongs to another rep");
        }
        return p;
    }
}
