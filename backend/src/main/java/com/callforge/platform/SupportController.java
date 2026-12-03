package com.callforge.platform;

import com.callforge.platform.SupportTickets.NewTicket;
import com.callforge.platform.SupportTickets.TicketView;
import com.callforge.shared.Page;
import com.callforge.shared.UserPrincipal;
import com.callforge.workspace.WorkspaceAccess;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@Tag(name = "Support")
@RestController
@RequestMapping("/api/v1")
class SupportController {

    private final SupportTickets tickets;
    private final FeatureFlags features;

    SupportController(SupportTickets tickets, FeatureFlags features) {
        this.tickets = tickets;
        this.features = features;
    }

    /** Works without a workspace, so that members of a suspended workspace can still report. */
    @PostMapping("/support/tickets")
    @ResponseStatus(HttpStatus.CREATED)
    TicketView submit(@AuthenticationPrincipal UserPrincipal user, @Valid @RequestBody NewTicket body) {
        return tickets.submit(user.id(), body);
    }

    @GetMapping("/support/tickets")
    Page<TicketView> mine(@AuthenticationPrincipal UserPrincipal user, @RequestParam(defaultValue = "0") int page,
                          @RequestParam(defaultValue = "20") int size) {
        return tickets.mine(user.id(), Math.max(0, page), Math.clamp(size, 1, 100));
    }

    /** The features available in the current workspace, for the UI to show or hide. */
    @GetMapping("/workspace/features")
    Map<Feature, Boolean> features(WorkspaceAccess access) {
        return features.forWorkspace(access.workspaceId());
    }
}
