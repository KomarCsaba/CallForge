package com.callforge.proposal;

import com.callforge.proposal.ProposalViews.BrandingView;
import com.callforge.proposal.ProposalViews.CreateProposal;
import com.callforge.proposal.ProposalViews.ProposalDetails;
import com.callforge.proposal.ProposalViews.ProposalSummary;
import com.callforge.proposal.ProposalViews.SaveProposal;
import com.callforge.workspace.WorkspaceAccess;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.jspecify.annotations.Nullable;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@Tag(name = "Proposals")
@RestController
@RequestMapping("/api/v1")
class ProposalController {

    private final Proposals proposals;

    ProposalController(Proposals proposals) {
        this.proposals = proposals;
    }

    @GetMapping("/proposals")
    List<ProposalSummary> list(WorkspaceAccess access, @RequestParam(required = false) @Nullable ProposalStatus status,
                               @RequestParam(required = false) @Nullable UUID leadId) {
        return proposals.list(access, status, leadId);
    }

    @PostMapping("/proposals")
    @ResponseStatus(HttpStatus.CREATED)
    ProposalDetails create(WorkspaceAccess access, @Valid @RequestBody CreateProposal body) {
        return proposals.create(access, body);
    }

    @GetMapping("/proposals/{id}")
    ProposalDetails get(WorkspaceAccess access, @PathVariable UUID id) {
        return proposals.get(access, id);
    }

    @PutMapping("/proposals/{id}")
    ProposalDetails update(WorkspaceAccess access, @PathVariable UUID id, @Valid @RequestBody SaveProposal body) {
        return proposals.update(access, id, body);
    }

    @PostMapping("/proposals/{id}/send")
    ProposalDetails send(WorkspaceAccess access, @PathVariable UUID id) {
        return proposals.send(access, id);
    }

    /** The draft as it would print now (without {@code version}) or a sent version. */
    @GetMapping(value = "/proposals/{id}/pdf", produces = MediaType.APPLICATION_PDF_VALUE)
    ResponseEntity<byte[]> pdf(WorkspaceAccess access, @PathVariable UUID id, @RequestParam(required = false) @Nullable Integer version) {
        return PdfResponse.of(proposals.pdf(access, id, version), "proposal-" + id + ".pdf");
    }

    @GetMapping("/proposal-branding")
    BrandingView branding(WorkspaceAccess access) {
        return proposals.branding(access);
    }

    @PutMapping("/proposal-branding")
    BrandingView saveBranding(WorkspaceAccess access, @Valid @RequestBody BrandingView body) {
        return proposals.saveBranding(access, body);
    }

    static final class PdfResponse {
        private PdfResponse() {
        }

        static ResponseEntity<byte[]> of(byte[] bytes, String filename) {
            return ResponseEntity.ok()
                    .contentType(MediaType.APPLICATION_PDF)
                    .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.inline().filename(filename).build().toString())
                    .header(HttpHeaders.CACHE_CONTROL, "private, no-store")
                    .body(bytes);
        }
    }
}
