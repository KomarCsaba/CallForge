package com.callforge.discovery;

import com.callforge.calling.CallingEngine;
import com.callforge.discovery.BusinessDirectory.Criteria;
import com.callforge.discovery.BusinessDirectory.Listing;
import com.callforge.discovery.DiscoveryModel.DiscoveryStatus;
import com.callforge.discovery.DiscoveryModel.ImportRequest;
import com.callforge.discovery.DiscoveryModel.ImportResult;
import com.callforge.discovery.DiscoveryModel.ResultView;
import com.callforge.discovery.DiscoveryModel.SearchRequest;
import com.callforge.discovery.DiscoveryModel.SearchSummary;
import com.callforge.discovery.DiscoveryModel.SearchView;
import com.callforge.discovery.DiscoveryModel.SourceView;
import com.callforge.discovery.DiscoveryModel.WebsiteCheckView;
import com.callforge.lead.LeadCommands.CreateLead;
import com.callforge.lead.LeadViews.LeadDetails;
import com.callforge.lead.Leads;
import com.callforge.lead.PhoneNumbers;
import com.callforge.platform.Feature;
import com.callforge.platform.FeatureFlags;
import com.callforge.shared.AuditEvent;
import com.callforge.shared.BadRequestException;
import com.callforge.shared.Ids;
import com.callforge.shared.NotFoundException;
import com.callforge.shared.TooManyRequestsException;
import com.callforge.workspace.Permission;
import com.callforge.workspace.WorkspaceAccess;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** Public API of the discovery module: directory search, website segmentation and import as leads. */
@Service
public class Discovery {

    private final JdbcClient jdbc;
    private final JsonMapper json;
    private final Map<String, BusinessDirectory> directories = new LinkedHashMap<>();
    private final WebsiteChecks checks;
    private final Leads leads;
    private final CallingEngine calling;
    private final FeatureFlags features;
    private final ApplicationEventPublisher events;
    private final int dailyQuota;

    Discovery(JdbcClient jdbc, JsonMapper json, List<BusinessDirectory> directories, WebsiteChecks checks, Leads leads,
              CallingEngine calling, FeatureFlags features, ApplicationEventPublisher events,
              @Value("${callforge.discovery.daily-search-quota:50}") int dailyQuota) {
        this.jdbc = jdbc;
        this.json = json;
        directories.stream().sorted((a, b) -> a.id().equals("DEMO") ? 1 : b.id().equals("DEMO") ? -1 : a.id().compareTo(b.id()))
                .forEach(d -> this.directories.put(d.id(), d));
        this.checks = checks;
        this.leads = leads;
        this.calling = calling;
        this.features = features;
        this.events = events;
        this.dailyQuota = dailyQuota;
    }

    public DiscoveryStatus status(WorkspaceAccess access) {
        access.require(Permission.VIEW_DATA);
        List<SourceView> sources = directories.values().stream().filter(BusinessDirectory::configured)
                .map(d -> new SourceView(d.id(), true)).toList();
        return new DiscoveryStatus(features.isEnabled(access.workspaceId(), Feature.LEAD_DISCOVERY), sources, dailyQuota,
                usedToday(access.workspaceId()));
    }

    private int usedToday(UUID workspaceId) {
        return jdbc.sql("select count(*) from discovery_searches where workspace_id = ? and created_at >= ?")
                .param(workspaceId).param(Timestamp.from(startOfDay())).query(Integer.class).single();
    }

    private static Instant startOfDay() {
        return LocalDate.now(ZoneOffset.UTC).atStartOfDay(ZoneOffset.UTC).toInstant();
    }

    // ------------------------------------------------------------------ search

    @Transactional
    public SearchView search(WorkspaceAccess access, SearchRequest request) {
        access.require(Permission.MANAGE_OWN_LEADS);
        features.require(access.workspaceId(), Feature.LEAD_DISCOVERY);
        if (blank(request.keywords()) && blank(request.industry())) {
            throw new BadRequestException("Give keywords or an industry");
        }
        BusinessDirectory directory = (request.source() == null
                ? directories.values().stream().filter(BusinessDirectory::configured).findFirst()
                : Optional.ofNullable(directories.get(request.source())).filter(BusinessDirectory::configured))
                .orElseThrow(() -> new BadRequestException("No business directory is configured"));
        // Serialise searches of one workspace so the daily quota cannot be overrun by parallel requests.
        jdbc.sql("select pg_advisory_xact_lock(hashtext(?))").param("discovery:" + access.workspaceId()).query().singleRow();
        if (usedToday(access.workspaceId()) >= dailyQuota) {
            throw new TooManyRequestsException("discovery-quota", "Daily search quota reached",
                    Duration.between(Instant.now(), startOfDay().plus(Duration.ofDays(1))));
        }
        String country = request.country() == null ? access.defaultRegion() : request.country().toUpperCase(Locale.ROOT);
        Criteria criteria = new Criteria(trim(request.keywords()), trim(request.industry()), trim(request.city()), country,
                request.limit() == null ? 20 : request.limit());
        List<Listing> listings;
        try {
            listings = directory.search(criteria);
        } catch (DirectoryException e) {
            throw new BadRequestException(e.getMessage());
        }
        UUID searchId = Ids.newId();
        Instant now = Instant.now();
        jdbc.sql("""
                        insert into discovery_searches (id, workspace_id, user_id, source, criteria, result_count, created_at)
                        values (?, ?, ?, ?, cast(? as jsonb), ?, ?)
                        """)
                .param(searchId).param(access.workspaceId()).param(access.userId()).param(directory.id())
                .param(json.writeValueAsString(criteria)).param(listings.size()).param(Timestamp.from(now)).update();
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (Listing l : listings) {
            if (!seen.add(l.externalId())) continue;
            UUID existing = matchExistingLead(access, l);
            jdbc.sql("""
                            insert into discovery_results (id, workspace_id, search_id, source, external_id, name, category, address,
                                                           city, country, phone, website, existing_lead_id, fetched_at)
                            values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                            """)
                    .param(Ids.newId()).param(access.workspaceId()).param(searchId).param(directory.id())
                    .param(cut(l.externalId(), 300)).param(cut(l.name(), 300)).param(cut(l.category(), 200))
                    .param(cut(l.address(), 500)).param(cut(l.city(), 150))
                    .param(l.country() == null || l.country().length() != 2 ? null : l.country().toUpperCase(Locale.ROOT))
                    .param(cut(l.phone(), 50)).param(cut(l.website(), 500)).param(existing).param(Timestamp.from(now)).update();
        }
        events.publishEvent(AuditEvent.workspace(access.workspaceId(), access.userId(), "discovery.searched", "discovery_search", searchId,
                Map.of("source", directory.id(), "results", listings.size())));
        return get(access, searchId);
    }

    /** A lead of the workspace with the same phone number, website domain, or name and city. */
    private @Nullable UUID matchExistingLead(WorkspaceAccess access, Listing l) {
        String e164 = l.phone() == null ? null
                : PhoneNumbers.toE164(l.phone(), l.country() == null ? access.defaultRegion() : l.country()).orElse(null);
        String domain = WebsiteAnalyzer.domainOf(l.website()).orElse(null);
        return jdbc.sql("""
                        select l.id from leads l join companies c on c.id = l.company_id
                         where l.workspace_id = :ws
                           and ((cast(:e164 as text) is not null and exists (select 1 from phone_numbers p
                                    where p.company_id = c.id and p.e164 = :e164))
                             or (cast(:domain as text) is not null and c.website is not null
                                 and regexp_replace(lower(c.website), '^(https?://)?(www\\.)?([^/:?#]+).*$', '\\3') = :domain)
                             or (cast(:city as text) is not null and lower(c.name) = lower(:name) and lower(c.city) = lower(:city)))
                         order by l.archived_at nulls first, l.created_at
                         limit 1
                        """)
                .param("ws", access.workspaceId()).param("e164", e164).param("domain", domain)
                .param("name", l.name()).param("city", l.city())
                .query(UUID.class).optional().orElse(null);
    }

    public List<SearchSummary> history(WorkspaceAccess access) {
        access.require(Permission.VIEW_DATA);
        return jdbc.sql("select * from discovery_searches where workspace_id = ? order by created_at desc limit 50")
                .param(access.workspaceId()).query(this::summary).list();
    }

    public SearchView get(WorkspaceAccess access, UUID searchId) {
        access.require(Permission.VIEW_DATA);
        SearchSummary summary = jdbc.sql("select * from discovery_searches where workspace_id = ? and id = ?")
                .param(access.workspaceId()).param(searchId).query(this::summary).optional()
                .orElseThrow(() -> new NotFoundException("Search", searchId));
        record Row(UUID id, String name, @Nullable String category, @Nullable String address, @Nullable String city,
                   @Nullable String country, @Nullable String phone, @Nullable String website, @Nullable UUID existing,
                   @Nullable UUID imported) {
        }
        List<Row> rows = jdbc.sql("select * from discovery_results where workspace_id = ? and search_id = ? order by name")
                .param(access.workspaceId()).param(searchId)
                .query((rs, i) -> new Row(rs.getObject("id", UUID.class), rs.getString("name"), rs.getString("category"),
                        rs.getString("address"), rs.getString("city"), rs.getString("country"), rs.getString("phone"),
                        rs.getString("website"), rs.getObject("existing_lead_id", UUID.class),
                        rs.getObject("imported_lead_id", UUID.class))).list();
        Map<String, WebsiteCheckView> byDomain = checks.forDomains(access.workspaceId(),
                rows.stream().map(r -> WebsiteAnalyzer.domainOf(r.website()).orElse(null)).filter(Objects::nonNull).distinct().toList());
        List<ResultView> results = rows.stream().map(r -> {
            WebsiteCheckView check = WebsiteAnalyzer.domainOf(r.website()).map(byDomain::get).orElse(null);
            return new ResultView(r.id(), r.name(), r.category(), r.address(), r.city(), r.country(), r.phone(), r.website(),
                    r.existing(), r.imported(), WebsiteChecks.segment(r.website(), check), check);
        }).toList();
        return new SearchView(summary, results);
    }

    private SearchSummary summary(ResultSet rs, int row) throws SQLException {
        return new SearchSummary(rs.getObject("id", UUID.class), rs.getString("source"),
                json.readValue(rs.getString("criteria"), Object.class), rs.getInt("result_count"),
                rs.getObject("user_id", UUID.class), rs.getTimestamp("created_at").toInstant());
    }

    // ------------------------------------------------------------------ website checks

    /** Queues website checks for the chosen results; returns how many results had a usable website. */
    public int checkWebsites(WorkspaceAccess access, UUID searchId, List<UUID> resultIds) {
        access.require(Permission.MANAGE_OWN_LEADS);
        features.require(access.workspaceId(), Feature.LEAD_DISCOVERY);
        List<String> websites = jdbc.sql("""
                        select website from discovery_results
                         where workspace_id = :ws and search_id = :search and id in (:ids) and website is not null
                        """)
                .param("ws", access.workspaceId()).param("search", searchId).param("ids", resultIds)
                .query(String.class).list();
        int queued = 0;
        for (String website : websites) if (checks.request(access.workspaceId(), website, false)) queued++;
        return queued;
    }

    public Optional<WebsiteCheckView> leadWebsite(WorkspaceAccess access, UUID leadId) {
        LeadDetails lead = leads.get(access, leadId);
        return WebsiteAnalyzer.domainOf(lead.company().website())
                .map(d -> checks.forDomains(access.workspaceId(), List.of(d)).get(d));
    }

    public Optional<WebsiteCheckView> checkLeadWebsite(WorkspaceAccess access, UUID leadId) {
        access.require(Permission.MANAGE_OWN_LEADS);
        features.require(access.workspaceId(), Feature.LEAD_DISCOVERY);
        LeadDetails lead = leads.get(access, leadId);
        if (!checks.request(access.workspaceId(), lead.company().website(), true)) {
            throw new BadRequestException("The lead has no usable website");
        }
        return leadWebsite(access, leadId);
    }

    // ------------------------------------------------------------------ import

    @Transactional
    public ImportResult importResults(WorkspaceAccess access, UUID searchId, ImportRequest request) {
        access.require(Permission.MANAGE_OWN_LEADS);
        features.require(access.workspaceId(), Feature.LEAD_DISCOVERY);
        SearchView search = get(access, searchId);
        String date = search.search().createdAt().atZone(ZoneOffset.UTC).toLocalDate().toString();
        int skipped = 0;
        List<UUID> created = new ArrayList<>();
        for (ResultView r : search.results()) {
            if (!request.resultIds().contains(r.id())) continue;
            if (r.importedLeadId() != null || r.existingLeadId() != null) {
                skipped++;
                continue;
            }
            // Recheck: a colleague may have added the company since the search.
            Listing listing = new Listing("", r.name(), r.category(), r.address(), r.city(), r.country(), r.phone(), r.website());
            if (matchExistingLead(access, listing) != null) {
                skipped++;
                continue;
            }
            String source = "discovery:" + search.search().source().toLowerCase(Locale.ROOT);
            String notes = "Source: " + search.search().source() + " (search of " + date + ")"
                    + (r.websiteCheck() != null && r.websiteCheck().score() != null
                    ? "\nWebsite score: " + r.websiteCheck().score() + "/100" : "");
            LeadDetails lead = leads.create(access, new CreateLead(cut(r.name(), 300), cut(r.category(), 150), null,
                    r.website(), r.city(), r.country(), cut(r.address(), 300), null, null, null, r.phone(), source,
                    r.segment() == DiscoveryModel.Segment.NONE || r.segment() == DiscoveryModel.Segment.OUTDATED ? 2 : null,
                    null, access.userId(), notes));
            jdbc.sql("update discovery_results set imported_lead_id = ? where id = ? and workspace_id = ?")
                    .param(lead.id()).param(r.id()).param(access.workspaceId()).update();
            created.add(lead.id());
        }
        if (request.campaignId() != null && !created.isEmpty()) {
            calling.enqueue(access, request.campaignId(), created, null);
        }
        events.publishEvent(AuditEvent.workspace(access.workspaceId(), access.userId(), "discovery.imported", "discovery_search", searchId,
                Map.of("imported", created.size(), "skipped", skipped)));
        return new ImportResult(created.size(), skipped, created);
    }

    private static boolean blank(@Nullable String s) {
        return s == null || s.isBlank();
    }

    private static @Nullable String trim(@Nullable String s) {
        return blank(s) ? null : s.trim();
    }

    private static @Nullable String cut(@Nullable String s, int max) {
        if (s == null) return null;
        String t = s.trim();
        return t.length() <= max ? t : t.substring(0, max);
    }
}
