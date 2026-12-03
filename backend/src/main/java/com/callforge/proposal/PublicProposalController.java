package com.callforge.proposal;

import com.callforge.proposal.ProposalViews.Decision;
import com.callforge.proposal.ProposalViews.PublicProposal;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/** Unauthenticated endpoints behind the customer's proposal link; the unguessable token is the credential. */
@Tag(name = "Public proposals")
@RestController
@RequestMapping("/api/v1/public/proposals/{token}")
class PublicProposalController {

    private final Proposals proposals;

    PublicProposalController(Proposals proposals) {
        this.proposals = proposals;
    }

    @GetMapping
    PublicProposal view(@PathVariable String token, HttpServletRequest request) {
        return proposals.view(token, client(request));
    }

    @GetMapping(value = "/pdf", produces = MediaType.APPLICATION_PDF_VALUE)
    ResponseEntity<byte[]> pdf(@PathVariable String token) {
        PublicProposal p = proposals.view(token, null);
        return ProposalController.PdfResponse.of(proposals.publicPdf(token), p.snapshot().number() + ".pdf");
    }

    @PostMapping("/accept")
    PublicProposal accept(@PathVariable String token, @Valid @RequestBody Decision body, HttpServletRequest request) {
        return proposals.decide(token, ProposalStatus.ACCEPTED, body, client(request));
    }

    @PostMapping("/reject")
    PublicProposal reject(@PathVariable String token, @Valid @RequestBody Decision body, HttpServletRequest request) {
        return proposals.decide(token, ProposalStatus.REJECTED, body, client(request));
    }

    private static ClientInfo client(HttpServletRequest request) {
        return new ClientInfo(request.getRemoteAddr(), request.getHeader("User-Agent"));
    }
}
