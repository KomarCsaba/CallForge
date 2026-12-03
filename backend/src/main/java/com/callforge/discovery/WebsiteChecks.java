package com.callforge.discovery;

import com.callforge.discovery.DiscoveryModel.Segment;
import com.callforge.discovery.DiscoveryModel.WebsiteCheckView;
import com.callforge.shared.Ids;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Queue of website analyses per workspace and domain. Requests are deduplicated by domain and a recent
 * result is reused; a worker claims pending checks with {@code SKIP LOCKED}, so several instances can run.
 */
@Component
class WebsiteChecks {

    private static final Logger log = LoggerFactory.getLogger(WebsiteChecks.class);
    static final int OUTDATED_BELOW = 70;

    private final JdbcClient jdbc;
    private final JsonMapper json;
    private final WebsiteAnalyzer analyzer;
    private final Duration maxAge;

    WebsiteChecks(JdbcClient jdbc, JsonMapper json, WebsiteAnalyzer analyzer,
                  @Value("${callforge.discovery.check-max-age:7d}") Duration maxAge) {
        this.jdbc = jdbc;
        this.json = json;
        this.analyzer = analyzer;
        this.maxAge = maxAge;
    }

    /** Queues a check unless one is pending or a recent result exists. Returns false if the URL is unusable. */
    boolean request(UUID workspaceId, @Nullable String url, boolean force) {
        Optional<String> domain = WebsiteAnalyzer.domainOf(url);
        if (domain.isEmpty()) return false;
        String normalized = url.trim().matches("(?i)^https?://.*") ? url.trim() : "https://" + url.trim();
        Instant staleBefore = force ? Instant.now().plusSeconds(1) : Instant.now().minus(maxAge);
        jdbc.sql("""
                        insert into website_checks (id, workspace_id, domain, url, status, requested_at)
                        values (?, ?, ?, ?, 'PENDING', now())
                        on conflict (workspace_id, domain) do update
                           set status = 'PENDING', url = excluded.url, requested_at = now()
                         where website_checks.status = 'DONE' and website_checks.checked_at < ?
                        """)
                .param(Ids.newId()).param(workspaceId).param(domain.get()).param(normalized).param(Timestamp.from(staleBefore))
                .update();
        return true;
    }

    Map<String, WebsiteCheckView> forDomains(UUID workspaceId, Collection<String> domains) {
        Map<String, WebsiteCheckView> result = new HashMap<>();
        if (domains.isEmpty()) return result;
        jdbc.sql("select * from website_checks where workspace_id = :ws and domain in (:domains)")
                .param("ws", workspaceId).param("domains", domains)
                .query(this::view).list().forEach(v -> result.put(v.domain(), v));
        return result;
    }

    static Segment segment(@Nullable String website, @Nullable WebsiteCheckView check) {
        if (WebsiteAnalyzer.domainOf(website).isEmpty()) return Segment.NONE;
        if (check == null) return Segment.UNCHECKED;
        return check.segment();
    }

    private WebsiteCheckView view(ResultSet rs, int row) throws SQLException {
        String status = rs.getString("status");
        Integer score = (Integer) rs.getObject("score");
        String raw = rs.getString("result");
        Object result = raw == null ? null : json.readValue(raw, Object.class);
        Segment segment;
        if (!"DONE".equals(status)) segment = Segment.PENDING;
        else if (score == null || score == 0 || raw != null && raw.contains("\"reachable\":false")) segment = Segment.UNREACHABLE;
        else segment = score < OUTDATED_BELOW ? Segment.OUTDATED : Segment.OK;
        Timestamp checked = rs.getTimestamp("checked_at");
        return new WebsiteCheckView(rs.getString("domain"), rs.getString("url"), status, score, result,
                rs.getTimestamp("requested_at").toInstant(), checked == null ? null : checked.toInstant(), segment);
    }

    @Scheduled(fixedDelayString = "${callforge.discovery.check-interval:5s}", initialDelayString = "15s")
    void processPending() {
        // A check that has been running for long was interrupted (e.g. a restart): queue it again.
        jdbc.sql("update website_checks set status = 'PENDING' where status = 'RUNNING' and requested_at < now() - interval '5 minutes'")
                .update();
        int processed;
        do {
            processed = processBatch(5);
        } while (processed == 5);
    }

    int processBatch(int size) {
        record Claimed(UUID id, String url) {
        }
        List<Claimed> claimed = jdbc.sql("""
                        update website_checks set status = 'RUNNING', requested_at = now()
                         where id in (select id from website_checks where status = 'PENDING'
                                      order by requested_at limit ? for update skip locked)
                        returning id, url
                        """).param(size)
                .query((rs, i) -> new Claimed(rs.getObject("id", UUID.class), rs.getString("url"))).list();
        for (Claimed c : claimed) {
            WebsiteAnalyzer.Result result;
            try {
                result = analyzer.analyze(c.url());
            } catch (RuntimeException e) {
                log.info("Website check of {} failed: {}", c.url(), e.toString());
                result = new WebsiteAnalyzer.Result(false, null, null, false, null, null, null, null, null, null, null, null,
                        null, 0, List.of(new WebsiteAnalyzer.Issue("UNREACHABLE", WebsiteAnalyzer.Severity.HIGH)));
            }
            jdbc.sql("update website_checks set status = 'DONE', score = ?, result = cast(? as jsonb), checked_at = now() where id = ?")
                    .param(result.score()).param(json.writeValueAsString(result)).param(c.id()).update();
        }
        return claimed.size();
    }
}
