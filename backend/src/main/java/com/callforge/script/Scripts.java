package com.callforge.script;

import com.callforge.calling.CallCompleted;
import com.callforge.campaign.Campaigns;
import com.callforge.script.ScriptContent.Response;
import com.callforge.script.ScriptContent.Step;
import com.callforge.script.ScriptViews.CallScript;
import com.callforge.script.ScriptViews.ObjectionView;
import com.callforge.script.ScriptViews.SaveObjection;
import com.callforge.script.ScriptViews.SaveScript;
import com.callforge.script.ScriptViews.ScriptDetails;
import com.callforge.script.ScriptViews.ScriptSummary;
import com.callforge.script.ScriptViews.ScriptVersionView;
import com.callforge.script.ScriptViews.VersionStats;
import com.callforge.script.ScriptViews.VersionSummary;
import com.callforge.shared.BadRequestException;
import com.callforge.shared.ConflictException;
import com.callforge.shared.NotFoundException;
import com.callforge.workspace.Permission;
import com.callforge.workspace.WorkspaceAccess;
import com.callforge.workspace.WorkspaceCreated;
import org.jspecify.annotations.Nullable;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/** Public API of the script module. */
@Service
@Transactional(readOnly = true)
public class Scripts {

    private final ScriptRepository scripts;
    private final ScriptVersionRepository versions;
    private final ObjectionRepository objections;
    private final Campaigns campaigns;
    private final JdbcClient jdbc;
    private final JsonMapper json;

    Scripts(ScriptRepository scripts, ScriptVersionRepository versions, ObjectionRepository objections,
            Campaigns campaigns, JdbcClient jdbc, JsonMapper json) {
        this.scripts = scripts;
        this.versions = versions;
        this.objections = objections;
        this.campaigns = campaigns;
        this.jdbc = jdbc;
        this.json = json;
    }

    // ------------------------------------------------------------------ scripts

    public List<ScriptSummary> list(WorkspaceAccess access) {
        access.require(Permission.VIEW_DATA);
        Map<UUID, List<UUID>> campaignsByScript = assignments(access.workspaceId());
        return scripts.findByWorkspaceIdOrderByName(access.workspaceId()).stream()
                .map(s -> summary(s, campaignsByScript.getOrDefault(s.getId(), List.of())))
                .toList();
    }

    public ScriptDetails get(WorkspaceAccess access, UUID id) {
        access.require(Permission.VIEW_DATA);
        Script script = load(access.workspaceId(), id);
        List<ScriptVersion> all = versions.findByScriptIdOrderByVersionNoDesc(id);
        ScriptVersion current = all.stream().filter(v -> v.getVersionNo() == script.getCurrentVersion()).findFirst().orElseThrow();
        return new ScriptDetails(summary(script, assignments(access.workspaceId()).getOrDefault(id, List.of())),
                parse(current.getContent()),
                all.stream().map(v -> new VersionSummary(v.getVersionNo(), v.getChangeNote(), v.getCreatedBy(), v.getCreatedAt())).toList(),
                script.getVersion());
    }

    public ScriptVersionView version(WorkspaceAccess access, UUID id, int versionNo) {
        access.require(Permission.VIEW_DATA);
        load(access.workspaceId(), id);
        ScriptVersion v = versions.findByScriptIdAndVersionNo(id, versionNo)
                .orElseThrow(() -> new NotFoundException("Script version", versionNo));
        return new ScriptVersionView(id, v.getVersionNo(), parse(v.getContent()), v.getChangeNote(), v.getCreatedAt());
    }

    @Transactional
    public ScriptDetails create(WorkspaceAccess access, SaveScript cmd) {
        access.require(Permission.MANAGE_CAMPAIGNS);
        Script script = new Script(access.workspaceId(), access.userId());
        appendVersion(script, cmd, access.userId());
        return get(access, script.getId());
    }

    /** Saves a new version; {@code cmd.version()} guards against overwriting someone else's edit. */
    @Transactional
    public ScriptDetails update(WorkspaceAccess access, UUID id, SaveScript cmd) {
        access.require(Permission.MANAGE_CAMPAIGNS);
        Script script = load(access.workspaceId(), id);
        if (cmd.version() != null && cmd.version() != script.getVersion()) {
            throw new ConflictException("The script was changed by someone else; reload it first");
        }
        appendVersion(script, cmd, access.userId());
        scripts.flush();
        return get(access, id);
    }

    @Transactional
    public ScriptSummary archive(WorkspaceAccess access, UUID id, boolean archived) {
        access.require(Permission.MANAGE_CAMPAIGNS);
        Script script = load(access.workspaceId(), id);
        script.setArchived(archived);
        if (archived) jdbc.sql("delete from campaign_scripts where script_id = ?").param(id).update();
        return summary(script, assignments(access.workspaceId()).getOrDefault(id, List.of()));
    }

    private void appendVersion(Script script, SaveScript cmd, UUID userId) {
        validate(cmd.content());
        int next = script.nextVersion(cmd.name(), cmd.description());
        scripts.save(script);
        versions.save(new ScriptVersion(script.getId(), script.getWorkspaceId(), next, json.writeValueAsString(normalize(cmd.content())),
                cmd.changeNote(), userId));
    }

    // ------------------------------------------------------------------ campaigns

    @Transactional
    public void assign(WorkspaceAccess access, UUID campaignId, @Nullable UUID scriptId) {
        access.require(Permission.MANAGE_CAMPAIGNS);
        campaigns.byId(access.workspaceId(), campaignId);
        jdbc.sql("delete from campaign_scripts where campaign_id = ?").param(campaignId).update();
        if (scriptId == null) return;
        Script script = load(access.workspaceId(), scriptId);
        if (script.getArchivedAt() != null) throw new BadRequestException("The script is archived");
        jdbc.sql("insert into campaign_scripts (campaign_id, workspace_id, script_id) values (?, ?, ?)")
                .params(campaignId, access.workspaceId(), scriptId).update();
    }

    public Optional<CallScript> forCampaign(WorkspaceAccess access, UUID campaignId) {
        access.require(Permission.VIEW_DATA);
        return scriptIdFor(access.workspaceId(), campaignId).map(scriptId -> {
            Script script = load(access.workspaceId(), scriptId);
            ScriptVersion current = versions.findByScriptIdAndVersionNo(scriptId, script.getCurrentVersion()).orElseThrow();
            return new CallScript(scriptId, script.getName(), current.getVersionNo(), parse(current.getContent()));
        });
    }

    public List<VersionStats> stats(WorkspaceAccess access, UUID scriptId) {
        access.require(Permission.VIEW_DATA);
        load(access.workspaceId(), scriptId);
        return jdbc.sql("""
                        select version_no, count(*) as calls,
                               count(*) filter (where reached_contact) as contacts,
                               count(*) filter (where positive) as positive
                          from script_call_stats where workspace_id = ? and script_id = ?
                         group by version_no order by version_no desc
                        """)
                .params(access.workspaceId(), scriptId)
                .query((rs, i) -> {
                    long calls = rs.getLong("calls");
                    long contacts = rs.getLong("contacts");
                    long positive = rs.getLong("positive");
                    return new VersionStats(rs.getInt("version_no"), calls, contacts, positive,
                            calls == 0 ? 0 : (double) contacts / calls, calls == 0 ? 0 : (double) positive / calls);
                })
                .list();
    }

    /** Remembers which script version the campaign used when the call was made. Idempotent per call. */
    @ApplicationModuleListener
    void on(CallCompleted event) {
        if (event.campaignId() == null) return;
        scriptIdFor(event.workspaceId(), event.campaignId()).ifPresent(scriptId -> {
            int versionNo = scripts.findById(scriptId).orElseThrow().getCurrentVersion();
            jdbc.sql("""
                            insert into script_call_stats (call_id, workspace_id, script_id, version_no, reached_contact, positive, completed_at)
                            values (?, ?, ?, ?, ?, ?, ?) on conflict (call_id) do nothing
                            """)
                    .params(event.callId(), event.workspaceId(), scriptId, versionNo, event.reachedContact(),
                            event.positive(), Timestamp.from(event.completedAt()))
                    .update();
        });
    }

    // ------------------------------------------------------------------ objections

    public List<ObjectionView> objections(WorkspaceAccess access) {
        access.require(Permission.VIEW_DATA);
        return objections.findByWorkspaceIdOrderBySortOrderAscCreatedAtAsc(access.workspaceId()).stream()
                .map(Objection::toView).toList();
    }

    @Transactional
    public ObjectionView createObjection(WorkspaceAccess access, SaveObjection cmd) {
        access.require(Permission.MANAGE_CAMPAIGNS);
        Objection objection = new Objection(access.workspaceId());
        objection.apply(cmd);
        return objections.save(objection).toView();
    }

    @Transactional
    public ObjectionView updateObjection(WorkspaceAccess access, UUID id, SaveObjection cmd) {
        access.require(Permission.MANAGE_CAMPAIGNS);
        Objection objection = loadObjection(access.workspaceId(), id);
        objection.apply(cmd);
        return objection.toView();
    }

    @Transactional
    public void deleteObjection(WorkspaceAccess access, UUID id) {
        access.require(Permission.MANAGE_CAMPAIGNS);
        objections.delete(loadObjection(access.workspaceId(), id));
    }

    // ------------------------------------------------------------------ defaults

    @EventListener
    @Transactional
    void on(WorkspaceCreated event) {
        DefaultScript defaults = DefaultScript.forLocale(event.locale());
        Script script = new Script(event.workspaceId(), event.ownerId());
        appendVersion(script, new SaveScript(defaults.name(), null, defaults.content(), null, null), event.ownerId());
        defaults.objections().forEach(o -> {
            Objection objection = new Objection(event.workspaceId());
            objection.apply(o);
            objections.save(objection);
        });
    }

    // ------------------------------------------------------------------ helpers

    /** Checks the graph: unique step ids, an existing start step and existing response targets. */
    static void validate(ScriptContent content) {
        Set<String> ids = new HashSet<>();
        for (Step step : content.steps()) {
            if (!ids.add(step.id())) throw new BadRequestException("Duplicate step id: " + step.id());
        }
        if (!ids.contains(content.startStepId())) throw new BadRequestException("Unknown start step: " + content.startStepId());
        for (Step step : content.steps()) {
            for (Response r : step.responses() == null ? List.<Response>of() : step.responses()) {
                if (r.nextStepId() != null && !r.nextStepId().isBlank() && !ids.contains(r.nextStepId())) {
                    throw new BadRequestException("Step '" + step.title() + "' points to an unknown step: " + r.nextStepId());
                }
            }
        }
    }

    private static ScriptContent normalize(ScriptContent content) {
        List<Step> steps = new ArrayList<>();
        for (Step s : content.steps()) {
            List<Response> responses = s.responses() == null ? List.of() : s.responses().stream()
                    .map(r -> new Response(r.label().trim(), r.nextStepId() == null || r.nextStepId().isBlank() ? null : r.nextStepId()))
                    .toList();
            steps.add(new Step(s.id(), s.title().trim(), s.body() == null ? "" : s.body(), responses));
        }
        return new ScriptContent(content.startStepId(), steps);
    }

    private ScriptContent parse(String content) {
        return json.readValue(content, ScriptContent.class);
    }

    private Optional<UUID> scriptIdFor(UUID workspaceId, UUID campaignId) {
        return jdbc.sql("select script_id from campaign_scripts where workspace_id = ? and campaign_id = ?")
                .params(workspaceId, campaignId).query(UUID.class).optional();
    }

    private Map<UUID, List<UUID>> assignments(UUID workspaceId) {
        return jdbc.sql("select script_id, campaign_id from campaign_scripts where workspace_id = ?")
                .param(workspaceId)
                .query((rs, i) -> Map.entry(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class)))
                .list().stream()
                .collect(Collectors.groupingBy(Map.Entry::getKey, Collectors.mapping(Map.Entry::getValue, Collectors.toList())));
    }

    private ScriptSummary summary(Script s, List<UUID> campaignIds) {
        return new ScriptSummary(s.getId(), s.getName(), s.getDescription(), s.getCurrentVersion(), s.getArchivedAt() != null,
                campaignIds, s.getUpdatedAt());
    }

    private Script load(UUID workspaceId, UUID id) {
        return scripts.findByIdAndWorkspaceId(id, workspaceId).orElseThrow(() -> new NotFoundException("Script", id));
    }

    private Objection loadObjection(UUID workspaceId, UUID id) {
        return objections.findByIdAndWorkspaceId(id, workspaceId).orElseThrow(() -> new NotFoundException("Objection", id));
    }
}
