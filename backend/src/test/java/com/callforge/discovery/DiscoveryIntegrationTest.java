package com.callforge.discovery;

import com.callforge.discovery.DiscoveryModel.ImportRequest;
import com.callforge.discovery.DiscoveryModel.ImportResult;
import com.callforge.discovery.DiscoveryModel.ResultView;
import com.callforge.discovery.DiscoveryModel.SearchRequest;
import com.callforge.discovery.DiscoveryModel.SearchView;
import com.callforge.discovery.DiscoveryModel.Segment;
import com.callforge.discovery.DiscoveryModel.WebsiteCheckView;
import com.callforge.lead.LeadCommands.CreateLead;
import com.callforge.lead.Leads;
import com.callforge.shared.ForbiddenException;
import com.callforge.shared.TooManyRequestsException;
import com.callforge.support.Fixtures;
import com.callforge.support.IntegrationTest;
import com.callforge.workspace.WorkspaceAccess;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DiscoveryIntegrationTest extends IntegrationTest {

    @Autowired Fixtures fixtures;
    @Autowired Discovery discovery;
    @Autowired WebsiteAnalyzer analyzer;
    @Autowired WebsiteChecks checks;
    @Autowired Leads leads;
    @Autowired JdbcClient jdbc;

    private static final String OLD_PAGE = """
            <html><head><title>Régi Pékség</title><script src="/js/jquery-1.12.4.min.js"></script></head>
            <body><table><tr><td>Friss kenyér minden nap</td></tr></table><p>© 2014 Régi Pékség</p></body></html>""";
    private static final String MODERN_PAGE = """
            <!doctype html><html><head><title>Modern Pékség</title>
            <meta name="viewport" content="width=device-width, initial-scale=1">
            <meta name="description" content="Kézműves pékáruk Szegeden"></head>
            <body><p>© %d Modern Pékség</p></body></html>""".formatted(java.time.Year.now().getValue());

    private static HttpServer server(String html) throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            byte[] body = html.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "text/html; charset=utf-8");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        return server;
    }

    private static String url(HttpServer server) {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @Test
    void searchRecordsSourceAndMarksCompaniesThatAreAlreadyLeads() {
        WorkspaceAccess access = fixtures.newWorkspace();
        UUID existing = leads.create(access, new CreateLead("Pék Szeged 1 Kft.", null, null, null, "Szeged", null, null, null, null,
                null, Fixtures.nextPhone(), "manual", null, null, null, null)).id();

        SearchView view = discovery.search(access, new SearchRequest(null, null, "pék", "Szeged", "HU", 6));

        assertThat(view.search().source()).isEqualTo("DEMO");
        assertThat(view.results()).hasSize(6);
        assertThat(view.results()).filteredOn(r -> existing.equals(r.existingLeadId())).extracting(ResultView::name)
                .containsExactly("Pék Szeged 1 Kft.");
        assertThat(view.results()).filteredOn(r -> r.website() == null).allMatch(r -> r.segment() == Segment.NONE).hasSize(2);
        assertThat(view.results()).filteredOn(r -> r.website() != null).allMatch(r -> r.segment() == Segment.UNCHECKED);
        assertThat(discovery.history(access)).singleElement().satisfies(s -> {
            assertThat(s.resultCount()).isEqualTo(6);
            assertThat(s.criteria()).isInstanceOf(Map.class);
        });
        assertThat(discovery.status(access).usedToday()).isEqualTo(1);
        // Other workspaces see nothing of it.
        assertThat(discovery.history(fixtures.newWorkspace())).isEmpty();
    }

    @Test
    void websiteAnalysisFlagsOutdatedSitesAndPassesModernOnes() throws IOException {
        HttpServer old = server(OLD_PAGE);
        HttpServer modern = server(MODERN_PAGE);
        try {
            WebsiteAnalyzer.Result oldResult = analyzer.analyze(url(old));
            assertThat(oldResult.reachable()).isTrue();
            assertThat(oldResult.https()).isFalse();
            assertThat(oldResult.jqueryVersion()).isEqualTo("1.12.4");
            assertThat(oldResult.copyrightYear()).isEqualTo(2014);
            assertThat(oldResult.issues()).extracting(WebsiteAnalyzer.Issue::code)
                    .contains("NO_HTTPS", "NOT_MOBILE_FRIENDLY", "OUTDATED_JQUERY", "OUTDATED_COPYRIGHT", "NO_DESCRIPTION");
            assertThat(oldResult.score()).isLessThan(WebsiteChecks.OUTDATED_BELOW);

            WebsiteAnalyzer.Result modernResult = analyzer.analyze(url(modern));
            assertThat(modernResult.issues()).extracting(WebsiteAnalyzer.Issue::code).containsExactly("NO_HTTPS");
            assertThat(modernResult.title()).isEqualTo("Modern Pékség");

            // Through the queue: deduplicated per domain, processed by the worker, shown as a segment.
            WorkspaceAccess access = fixtures.newWorkspace();
            assertThat(checks.request(access.workspaceId(), url(old), false)).isTrue();
            assertThat(checks.request(access.workspaceId(), url(old) + "/other", false)).isTrue();
            assertThat(checks.forDomains(access.workspaceId(), List.of("127.0.0.1")).get("127.0.0.1").segment())
                    .isEqualTo(Segment.PENDING);
            checks.processBatch(10);
            WebsiteCheckView done = checks.forDomains(access.workspaceId(), List.of("127.0.0.1")).get("127.0.0.1");
            assertThat(done.status()).isEqualTo("DONE");
            assertThat(done.segment()).isEqualTo(Segment.OUTDATED);
            assertThat(jdbc.sql("select count(*) from website_checks where workspace_id = ?").param(access.workspaceId())
                    .query(Integer.class).single()).isEqualTo(1);
        } finally {
            old.stop(0);
            modern.stop(0);
        }
    }

    @Test
    void websiteCheckRefusesPrivateAndNonWebAddresses() throws IOException {
        WebsiteAnalyzer strict = new WebsiteAnalyzer(false);
        for (String blocked : List.of("http://127.0.0.1/", "http://10.1.2.3/", "http://192.168.0.1/", "http://169.254.169.254/latest/",
                "http://[::1]/", "http://[::ffff:127.0.0.1]/", "http://[fd00::1]/", "http://100.64.0.1/", "http://0.0.0.0/",
                "file:///etc/passwd", "ftp://example.com/", "http://user:pw@example.com/", "http://8.8.8.8:8080/")) {
            assertThatThrownBy(() -> strict.guard(URI.create(blocked))).as(blocked).isInstanceOf(WebsiteAnalyzer.BlockedException.class);
        }
        assertThat(WebsiteAnalyzer.isPublic(InetAddress.getByName("8.8.8.8"))).isTrue();
        assertThat(WebsiteAnalyzer.isPublic(InetAddress.getByName("2001:4860:4860::8888"))).isTrue();
        assertThat(strict.analyze("http://169.254.169.254").issues()).extracting(WebsiteAnalyzer.Issue::code)
                .containsExactly("BLOCKED_ADDRESS");
        assertThat(WebsiteAnalyzer.domainOf("WWW.Példa.hu/kapcsolat")).contains("xn--plda-bpa.hu");
        assertThat(WebsiteAnalyzer.domainOf("localhost")).isEmpty();
    }

    @Test
    void importCreatesLeadsWithTheirSourceOnceAndCanFillACampaign() {
        WorkspaceAccess access = fixtures.newWorkspace();
        var campaign = fixtures.activeCampaign(access, 3);
        SearchView view = discovery.search(access, new SearchRequest("DEMO", "webshop", null, "Debrecen", null, 4));
        List<UUID> all = view.results().stream().map(ResultView::id).toList();

        ImportResult first = discovery.importResults(access, view.search().id(), new ImportRequest(all, campaign.id()));
        assertThat(first.imported()).isEqualTo(4);
        var lead = leads.get(access, first.leadIds().getFirst());
        assertThat(lead.source()).isEqualTo("discovery:demo");
        assertThat(lead.notes()).startsWith("Source: DEMO");
        assertThat(lead.ownerId()).isEqualTo(access.userId());
        assertThat(jdbc.sql("select count(*) from call_queue_items where campaign_id = ?").param(campaign.id())
                .query(Integer.class).single()).isEqualTo(4);

        ImportResult again = discovery.importResults(access, view.search().id(), new ImportRequest(all, null));
        assertThat(again.imported()).isZero();
        assertThat(again.skipped()).isEqualTo(4);

        // A new search now recognises them as existing leads.
        SearchView repeat = discovery.search(access, new SearchRequest("DEMO", "webshop", null, "Debrecen", null, 4));
        assertThat(repeat.results()).allMatch(r -> r.existingLeadId() != null);
    }

    @Test
    void searchesAreLimitedPerDayAndByTheFeatureFlag() {
        WorkspaceAccess access = fixtures.newWorkspace();
        for (int i = 0; i < 50; i++) {
            jdbc.sql("insert into discovery_searches (id, workspace_id, user_id, source, criteria, created_at) values (?, ?, ?, 'DEMO', '{}', now())")
                    .param(UUID.randomUUID()).param(access.workspaceId()).param(access.userId()).update();
        }
        assertThatThrownBy(() -> discovery.search(access, new SearchRequest(null, "fodrász", null, null, null, 5)))
                .isInstanceOf(TooManyRequestsException.class);

        WorkspaceAccess other = fixtures.newWorkspace();
        jdbc.sql("insert into workspace_features (workspace_id, key, enabled, updated_at) values (?, 'LEAD_DISCOVERY', false, now())")
                .param(other.workspaceId()).update();
        assertThatThrownBy(() -> discovery.search(other, new SearchRequest(null, "fodrász", null, null, null, 5)))
                .isInstanceOf(ForbiddenException.class);
        assertThat(discovery.status(other).enabled()).isFalse();
    }
}
