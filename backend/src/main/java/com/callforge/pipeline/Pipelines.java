package com.callforge.pipeline;

import com.callforge.calling.CallCompleted;
import com.callforge.campaign.Campaigns;
import com.callforge.lead.LeadStatus;
import com.callforge.lead.Leads;
import com.callforge.pipeline.DealCommands.CreateDeal;
import com.callforge.pipeline.DealCommands.MoveDeal;
import com.callforge.pipeline.DealCommands.SaveDeal;
import com.callforge.pipeline.DealCommands.SavePipeline;
import com.callforge.pipeline.DealCommands.SaveStage;
import com.callforge.pipeline.PipelineViews.DealDetails;
import com.callforge.pipeline.PipelineViews.DealView;
import com.callforge.pipeline.PipelineViews.PipelineView;
import com.callforge.shared.BadRequestException;
import com.callforge.shared.ConflictException;
import com.callforge.shared.ForbiddenException;
import com.callforge.shared.NotFoundException;
import com.callforge.workspace.Permission;
import com.callforge.workspace.WorkspaceAccess;
import com.callforge.workspace.WorkspaceCreated;
import com.callforge.workspace.Workspaces;
import org.jspecify.annotations.Nullable;
import org.springframework.context.event.EventListener;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Public API of the pipeline module. */
@Service
@Transactional(readOnly = true)
public class Pipelines {

    /** Won and lost deals stay on the board for this long after closing. */
    static final Duration CLOSED_VISIBLE_FOR = Duration.ofDays(30);

    private final PipelineRepository pipelines;
    private final StageRepository stages;
    private final DealRepository deals;
    private final DealStageChangeRepository history;
    private final Leads leads;
    private final Campaigns campaigns;
    private final Workspaces workspaces;
    private final org.springframework.context.ApplicationEventPublisher events;

    Pipelines(PipelineRepository pipelines, StageRepository stages, DealRepository deals,
              DealStageChangeRepository history, Leads leads, Campaigns campaigns, Workspaces workspaces,
              org.springframework.context.ApplicationEventPublisher events) {
        this.events = events;
        this.pipelines = pipelines;
        this.stages = stages;
        this.deals = deals;
        this.history = history;
        this.leads = leads;
        this.campaigns = campaigns;
        this.workspaces = workspaces;
    }

    // ------------------------------------------------------------------ pipelines

    @EventListener
    @Transactional
    void on(WorkspaceCreated event) {
        boolean english = "en".equals(event.locale());
        Pipeline pipeline = pipelines.save(new Pipeline(event.workspaceId(), english ? "Sales" : "Értékesítés", true));
        String[][] defaults = english
                ? new String[][]{{"Interested", "OPEN", "10"}, {"Negotiation", "OPEN", "30"}, {"Proposal", "OPEN", "60"},
                                 {"Won", "WON", "100"}, {"Lost", "LOST", "0"}}
                : new String[][]{{"Érdeklődő", "OPEN", "10"}, {"Tárgyalás", "OPEN", "30"}, {"Ajánlat", "OPEN", "60"},
                                 {"Megnyert", "WON", "100"}, {"Elveszett", "LOST", "0"}};
        for (int i = 0; i < defaults.length; i++) {
            Stage stage = new Stage(pipeline.getId(), event.workspaceId());
            stage.apply(defaults[i][0], StageKind.valueOf(defaults[i][1]), Integer.parseInt(defaults[i][2]), (i + 1) * 10);
            stages.save(stage);
        }
    }

    public List<PipelineView> list(WorkspaceAccess access) {
        access.require(Permission.VIEW_DATA);
        Map<UUID, List<Stage>> byPipeline = stages.findByWorkspaceIdOrderBySortOrder(access.workspaceId()).stream()
                .collect(Collectors.groupingBy(Stage::getPipelineId));
        return pipelines.findByWorkspaceIdOrderByCreatedAt(access.workspaceId()).stream()
                .map(p -> view(p, byPipeline.getOrDefault(p.getId(), List.of())))
                .toList();
    }

    @Transactional
    public PipelineView create(WorkspaceAccess access, SavePipeline cmd) {
        access.require(Permission.MANAGE_WORKSPACE);
        Pipeline pipeline = pipelines.save(new Pipeline(access.workspaceId(), cmd.name().trim(), false));
        return view(pipeline, saveStages(access, pipeline, cmd.stages()));
    }

    /**
     * Renames the pipeline and replaces its stages in the given order. Stages with an id are
     * updated, new ones created; a stage left out is deleted only if no deal sits in it.
     */
    @Transactional
    public PipelineView update(WorkspaceAccess access, UUID id, SavePipeline cmd) {
        access.require(Permission.MANAGE_WORKSPACE);
        Pipeline pipeline = pipelines.findByIdAndWorkspaceId(id, access.workspaceId())
                .orElseThrow(() -> new NotFoundException("Pipeline", id));
        pipeline.setName(cmd.name().trim());
        return view(pipeline, saveStages(access, pipeline, cmd.stages()));
    }

    private List<Stage> saveStages(WorkspaceAccess access, Pipeline pipeline, List<SaveStage> requested) {
        if (requested.stream().noneMatch(s -> s.kind() == StageKind.OPEN)) {
            throw new BadRequestException("A pipeline needs at least one open stage");
        }
        Map<UUID, Stage> existing = stages.findByPipelineIdOrderBySortOrder(pipeline.getId()).stream()
                .collect(Collectors.toMap(Stage::getId, Function.identity()));
        Set<UUID> kept = new HashSet<>();
        List<Stage> result = new ArrayList<>();
        int order = 10;
        for (SaveStage s : requested) {
            Stage stage;
            if (s.id() != null) {
                stage = existing.get(s.id());
                if (stage == null) throw new NotFoundException("Stage", s.id());
                kept.add(s.id());
            } else {
                stage = new Stage(pipeline.getId(), access.workspaceId());
            }
            stage.apply(s.name(), s.kind(), s.probability(), order);
            order += 10;
            result.add(stages.save(stage));
        }
        for (Stage removed : existing.values()) {
            if (kept.contains(removed.getId())) continue;
            if (deals.existsByStageId(removed.getId())) {
                throw new ConflictException("Move the deals out of a stage before deleting it");
            }
            stages.delete(removed);
        }
        return result;
    }

    private PipelineView view(Pipeline p, List<Stage> pipelineStages) {
        return new PipelineView(p.getId(), p.getName(), p.isDefaultPipeline(),
                pipelineStages.stream().map(Stage::toView).toList());
    }

    // ------------------------------------------------------------------ deals

    /** Open deals of the pipeline plus deals closed in the last 30 days. Reps see only their own unless they may see the team's. */
    public List<DealView> board(WorkspaceAccess access, UUID pipelineId, @Nullable UUID ownerId) {
        access.require(Permission.VIEW_DATA);
        UUID owner = access.can(Permission.MANAGE_ALL_LEADS) || access.can(Permission.VIEW_TEAM_STATS)
                ? ownerId : access.userId();
        List<Deal> found = deals.board(access.workspaceId(), pipelineId, owner, Instant.now().minus(CLOSED_VISIBLE_FOR));
        return views(access.workspaceId(), found);
    }

    public List<DealView> forLead(WorkspaceAccess access, UUID leadId) {
        access.require(Permission.VIEW_DATA);
        return views(access.workspaceId(), deals.findByWorkspaceIdAndLeadIdOrderByCreatedAtDesc(access.workspaceId(), leadId));
    }

    public DealDetails get(WorkspaceAccess access, UUID id) {
        access.require(Permission.VIEW_DATA);
        Deal deal = load(access.workspaceId(), id);
        return new DealDetails(view(deal), history.findByDealIdOrderByChangedAt(id).stream()
                .map(DealStageChange::toView).toList());
    }

    /** Deal for other modules (e.g. proposals) that already checked access. */
    public DealView byId(UUID workspaceId, UUID id) {
        return view(load(workspaceId, id));
    }

    @Transactional
    public DealView create(WorkspaceAccess access, CreateDeal cmd) {
        access.require(Permission.MANAGE_OWN_LEADS);
        if (!leads.exists(access.workspaceId(), cmd.leadId())) throw new NotFoundException("Lead", cmd.leadId());
        Stage stage = cmd.stageId() != null ? loadStage(access.workspaceId(), cmd.stageId()) : firstOpenStage(access.workspaceId());
        Deal deal = new Deal(access.workspaceId(), stage.getPipelineId(), cmd.leadId(), access.currency(), access.userId(), null);
        deal.apply(validated(access, cmd.deal(), null));
        if (cmd.deal().ownerId() == null) deal.setOwnerId(access.userId());
        deal.moveTo(stage, deals.maxPosition(stage.getId()) + 1, null);
        deals.save(deal);
        recordStageChange(access.workspaceId(), deal, null, stage.getId(), access.userId());
        syncLead(deal, access.userId());
        return view(deal);
    }

    @Transactional
    public DealView update(WorkspaceAccess access, UUID id, SaveDeal cmd) {
        Deal deal = loadEditable(access, id);
        deal.apply(validated(access, cmd, deal));
        return view(deal);
    }

    @Transactional
    public DealView move(WorkspaceAccess access, UUID id, MoveDeal cmd) {
        Deal deal = loadEditable(access, id);
        Stage target = loadStage(access.workspaceId(), cmd.stageId());
        UUID from = deal.getStageId();
        double position = cmd.position() != null ? cmd.position() : deals.maxPosition(target.getId()) + 1;
        deal.moveTo(target, position, cmd.lostReason());
        if (!Objects.equals(from, target.getId())) {
            recordStageChange(access.workspaceId(), deal, from, target.getId(), access.userId());
            syncLead(deal, access.userId());
        }
        return view(deal);
    }

    /**
     * Closes a deal as won on behalf of another module (an accepted proposal), taking over the
     * accepted value. Already closed deals are left alone.
     */
    @Transactional
    public void closeWon(UUID workspaceId, UUID dealId, java.math.BigDecimal value, @Nullable UUID actorId) {
        Deal deal = deals.findByIdAndWorkspaceId(dealId, workspaceId).orElse(null);
        if (deal == null || deal.getStatus() != DealStatus.OPEN) return;
        Stage wonStage = stages.findByPipelineIdOrderBySortOrder(stageOf(deal).getPipelineId()).stream()
                .filter(s -> s.getKind() == StageKind.WON).findFirst().orElse(null);
        if (wonStage == null) return;
        UUID from = deal.getStageId();
        deal.setValue(value);
        deal.moveTo(wonStage, deals.maxPosition(wonStage.getId()) + 1, null);
        recordStageChange(workspaceId, deal, from, wonStage.getId(), actorId);
        syncLead(deal, actorId);
    }

    @Transactional
    public void delete(WorkspaceAccess access, UUID id) {
        access.require(Permission.MANAGE_ALL_LEADS);
        deals.delete(load(access.workspaceId(), id));
    }

    /**
     * A positive call outcome opens a deal for the lead unless one is already open; a won outcome
     * closes the open deal as won (or records a won deal directly). Idempotent per call.
     */
    @ApplicationModuleListener
    void on(CallCompleted event) {
        boolean won = "WON".equals(event.outcomeCode());
        if (!event.positive() && !won) return;
        if (deals.existsBySourceCallId(event.callId())) return;
        List<Deal> open = deals.openForLead(event.workspaceId(), event.leadId());
        if (!won && !open.isEmpty()) return;
        WorkspaceAccess access = workspaces.access(event.workspaceId(), event.userId()).orElse(null);
        if (access == null) return;

        Deal deal;
        if (open.isEmpty()) {
            Stage first = firstOpenStage(event.workspaceId());
            deal = new Deal(event.workspaceId(), first.getPipelineId(), event.leadId(), access.currency(), event.userId(), event.callId());
            deal.setTitle(event.companyName() != null ? event.companyName() : "Deal");
            deal.setOwnerId(event.userId());
            deal.setCampaignId(event.campaignId());
            if (event.campaignId() != null) deal.setValueIfMissing(campaigns.byId(event.workspaceId(), event.campaignId()).offerValue());
            deal.moveTo(first, deals.maxPosition(first.getId()) + 1, null);
            deals.save(deal);
            recordStageChange(event.workspaceId(), deal, null, first.getId(), event.userId());
        } else {
            deal = open.getFirst();
        }
        if (won) {
            Stage wonStage = stages.findByPipelineIdOrderBySortOrder(stageOf(deal).getPipelineId()).stream()
                    .filter(s -> s.getKind() == StageKind.WON).findFirst().orElse(null);
            if (wonStage != null) {
                UUID from = deal.getStageId();
                deal.moveTo(wonStage, deals.maxPosition(wonStage.getId()) + 1, null);
                recordStageChange(event.workspaceId(), deal, from, wonStage.getId(), event.userId());
            }
        }
    }

    // ------------------------------------------------------------------ helpers

    private SaveDeal validated(WorkspaceAccess access, SaveDeal cmd, @Nullable Deal existing) {
        if (cmd.ownerId() != null && !cmd.ownerId().equals(access.userId())) {
            if (!access.can(Permission.ASSIGN_LEADS)) throw new ForbiddenException("You cannot assign deals to others");
            if (!workspaces.isMember(access.workspaceId(), cmd.ownerId())) throw new BadRequestException("Owner is not a member");
        }
        if (cmd.campaignId() != null) campaigns.byId(access.workspaceId(), cmd.campaignId());
        if (existing != null && cmd.ownerId() == null && existing.getOwnerId() != null
                && !access.can(Permission.ASSIGN_LEADS)) {
            throw new ForbiddenException("You cannot unassign deals");
        }
        return cmd;
    }

    /** A won deal marks the lead as won; a lost deal with no other open deal marks it lost. */
    private void syncLead(Deal deal, UUID userId) {
        if (deal.getStatus() == DealStatus.WON) {
            leads.markStatus(deal.getWorkspaceId(), deal.getLeadId(), LeadStatus.WON, userId);
        } else if (deal.getStatus() == DealStatus.LOST
                && deals.openForLead(deal.getWorkspaceId(), deal.getLeadId()).isEmpty()) {
            leads.markStatus(deal.getWorkspaceId(), deal.getLeadId(), LeadStatus.LOST, userId);
        }
    }

    private Stage firstOpenStage(UUID workspaceId) {
        Pipeline pipeline = pipelines.findByWorkspaceIdAndDefaultPipelineTrue(workspaceId)
                .orElseThrow(() -> new ConflictException("The workspace has no default pipeline"));
        return stages.findByPipelineIdOrderBySortOrder(pipeline.getId()).stream()
                .filter(s -> s.getKind() == StageKind.OPEN).findFirst()
                .orElseThrow(() -> new ConflictException("The default pipeline has no open stage"));
    }

    private Stage stageOf(Deal deal) {
        return stages.findById(deal.getStageId()).orElseThrow();
    }

    private Stage loadStage(UUID workspaceId, UUID id) {
        return stages.findByIdAndWorkspaceId(id, workspaceId).orElseThrow(() -> new NotFoundException("Stage", id));
    }

    private Deal load(UUID workspaceId, UUID id) {
        return deals.findByIdAndWorkspaceId(id, workspaceId).orElseThrow(() -> new NotFoundException("Deal", id));
    }

    /** Managers edit every deal; sales reps edit their own and unassigned deals. */
    private Deal loadEditable(WorkspaceAccess access, UUID id) {
        access.require(Permission.MANAGE_OWN_LEADS);
        Deal deal = load(access.workspaceId(), id);
        if (!access.can(Permission.MANAGE_ALL_LEADS) && deal.getOwnerId() != null
                && !deal.getOwnerId().equals(access.userId())) {
            throw new ForbiddenException("This deal belongs to another rep");
        }
        return deal;
    }

    private DealView view(Deal deal) {
        return views(deal.getWorkspaceId(), List.of(deal)).getFirst();
    }

    private List<DealView> views(UUID workspaceId, List<Deal> list) {
        Map<UUID, String> names = leads.companyNames(workspaceId, list.stream().map(Deal::getLeadId).collect(Collectors.toSet()));
        Map<UUID, Stage> stageById = stages.findByWorkspaceIdOrderBySortOrder(workspaceId).stream()
                .collect(Collectors.toMap(Stage::getId, Function.identity()));
        return list.stream()
                .map(d -> d.toView(names.getOrDefault(d.getLeadId(), "?"), stageById.get(d.getStageId())))
                .toList();
    }

    private void recordStageChange(UUID workspaceId, Deal deal, @Nullable UUID from, UUID to, @Nullable UUID actorId) {
        DealStageChange change = history.save(new DealStageChange(workspaceId, deal.getId(), from, to, actorId));
        events.publishEvent(new DealStageChanged(workspaceId, change.getId(), deal.getId(), deal.getLeadId(), from, to,
                deal.getStatus(), deal.getOwnerId(), deal.getValue(), actorId));
    }
}
