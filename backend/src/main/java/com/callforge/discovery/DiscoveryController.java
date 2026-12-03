package com.callforge.discovery;

import com.callforge.discovery.DiscoveryModel.DiscoveryStatus;
import com.callforge.discovery.DiscoveryModel.ImportRequest;
import com.callforge.discovery.DiscoveryModel.ImportResult;
import com.callforge.discovery.DiscoveryModel.ResultSelection;
import com.callforge.discovery.DiscoveryModel.SearchRequest;
import com.callforge.discovery.DiscoveryModel.SearchSummary;
import com.callforge.discovery.DiscoveryModel.SearchView;
import com.callforge.discovery.DiscoveryModel.WebsiteCheckView;
import com.callforge.workspace.WorkspaceAccess;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
class DiscoveryController {

    private final Discovery discovery;

    DiscoveryController(Discovery discovery) {
        this.discovery = discovery;
    }

    @GetMapping("/discovery/status")
    DiscoveryStatus status(WorkspaceAccess access) {
        return discovery.status(access);
    }

    @PostMapping("/discovery/searches")
    SearchView search(WorkspaceAccess access, @Valid @RequestBody SearchRequest body) {
        return discovery.search(access, body);
    }

    @GetMapping("/discovery/searches")
    List<SearchSummary> history(WorkspaceAccess access) {
        return discovery.history(access);
    }

    @GetMapping("/discovery/searches/{id}")
    SearchView get(WorkspaceAccess access, @PathVariable UUID id) {
        return discovery.get(access, id);
    }

    @PostMapping("/discovery/searches/{id}/website-checks")
    Map<String, Integer> check(WorkspaceAccess access, @PathVariable UUID id, @Valid @RequestBody ResultSelection body) {
        return Map.of("queued", discovery.checkWebsites(access, id, body.resultIds()));
    }

    @PostMapping("/discovery/searches/{id}/import")
    ImportResult importResults(WorkspaceAccess access, @PathVariable UUID id, @Valid @RequestBody ImportRequest body) {
        return discovery.importResults(access, id, body);
    }

    @GetMapping("/leads/{leadId}/website-check")
    ResponseEntity<WebsiteCheckView> leadWebsite(WorkspaceAccess access, @PathVariable UUID leadId) {
        return discovery.leadWebsite(access, leadId).map(ResponseEntity::ok).orElse(ResponseEntity.noContent().build());
    }

    @PostMapping("/leads/{leadId}/website-check")
    ResponseEntity<WebsiteCheckView> checkLeadWebsite(WorkspaceAccess access, @PathVariable UUID leadId) {
        return discovery.checkLeadWebsite(access, leadId).map(ResponseEntity::ok).orElse(ResponseEntity.accepted().build());
    }
}
