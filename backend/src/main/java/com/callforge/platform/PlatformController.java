package com.callforge.platform;

import com.callforge.identity.PlatformOperators;
import com.callforge.platform.FeatureFlags.FlagView;
import com.callforge.platform.SupportTickets.Category;
import com.callforge.platform.SupportTickets.TicketStatus;
import com.callforge.platform.SupportTickets.TicketView;
import com.callforge.shared.Page;
import com.callforge.shared.UserPrincipal;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/** Operator console API; every endpoint first checks {@link PlatformOperators#require}. */
@Tag(name = "Platform administration")
@RestController
@RequestMapping("/api/v1/platform")
class PlatformController {

    private final PlatformOperators operators;
    private final PlatformAdmin admin;
    private final FeatureFlags features;
    private final SupportTickets tickets;

    PlatformController(PlatformOperators operators, PlatformAdmin admin, FeatureFlags features, SupportTickets tickets) {
        this.operators = operators;
        this.admin = admin;
        this.features = features;
        this.tickets = tickets;
    }

    record ReasonRequest(@NotBlank @Size(max = 500) String reason) {
    }

    record FlagRequest(boolean enabled) {
    }

    /** {@code enabled} null: remove the workspace's override. */
    record OverrideRequest(@Nullable Boolean enabled) {
    }

    record TicketUpdate(@NotNull TicketStatus status, @Nullable @Size(max = 5000) String operatorNote) {
    }

    private UUID op(UserPrincipal principal) {
        operators.require(principal);
        return principal.id();
    }

    private static int size(int size) {
        return Math.clamp(size, 1, 100);
    }

    @GetMapping("/overview")
    PlatformAdmin.Overview overview(@AuthenticationPrincipal UserPrincipal p) {
        op(p);
        return admin.overview();
    }

    @GetMapping("/health")
    PlatformAdmin.Health health(@AuthenticationPrincipal UserPrincipal p) {
        op(p);
        return admin.health();
    }

    @GetMapping("/workspaces")
    Page<PlatformAdmin.WorkspaceRow> workspaces(@AuthenticationPrincipal UserPrincipal p, @RequestParam(required = false) @Nullable String q,
                                                @RequestParam(required = false) @Nullable Boolean suspended,
                                                @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "25") int size) {
        op(p);
        return admin.workspaces(q, suspended, Math.max(0, page), size(size));
    }

    @GetMapping("/workspaces/{id}")
    PlatformAdmin.WorkspaceDetails workspace(@AuthenticationPrincipal UserPrincipal p, @PathVariable UUID id) {
        return admin.workspace(id, op(p));
    }

    @PostMapping("/workspaces/{id}/suspend")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void suspend(@AuthenticationPrincipal UserPrincipal p, @PathVariable UUID id, @Valid @RequestBody ReasonRequest body) {
        admin.suspend(id, body.reason(), op(p));
    }

    @PostMapping("/workspaces/{id}/reactivate")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void reactivate(@AuthenticationPrincipal UserPrincipal p, @PathVariable UUID id) {
        admin.reactivate(id, op(p));
    }

    @PutMapping("/workspaces/{id}/features/{feature}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void setOverride(@AuthenticationPrincipal UserPrincipal p, @PathVariable UUID id, @PathVariable Feature feature,
                     @RequestBody OverrideRequest body) {
        features.setOverride(id, feature, body.enabled(), op(p));
    }

    @GetMapping("/users")
    Page<PlatformAdmin.UserRow> users(@AuthenticationPrincipal UserPrincipal p, @RequestParam(required = false) @Nullable String q,
                                      @RequestParam(required = false) @Nullable Boolean disabled,
                                      @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "25") int size) {
        op(p);
        return admin.users(q, disabled, Math.max(0, page), size(size));
    }

    @PostMapping("/users/{id}/disable")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void disable(@AuthenticationPrincipal UserPrincipal p, @PathVariable UUID id, @Valid @RequestBody ReasonRequest body) {
        admin.disableUser(id, body.reason(), op(p));
    }

    @PostMapping("/users/{id}/enable")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void enable(@AuthenticationPrincipal UserPrincipal p, @PathVariable UUID id) {
        admin.enableUser(id, op(p));
    }

    @GetMapping("/features")
    List<FlagView> flags(@AuthenticationPrincipal UserPrincipal p) {
        op(p);
        return features.global();
    }

    @PutMapping("/features/{feature}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void setFlag(@AuthenticationPrincipal UserPrincipal p, @PathVariable Feature feature, @RequestBody FlagRequest body) {
        features.setGlobal(feature, body.enabled(), op(p));
    }

    @GetMapping("/tickets")
    Page<TicketView> tickets(@AuthenticationPrincipal UserPrincipal p, @RequestParam(required = false) @Nullable TicketStatus status,
                             @RequestParam(required = false) @Nullable Category category,
                             @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "25") int size) {
        op(p);
        return tickets.all(status, category, Math.max(0, page), size(size));
    }

    @PutMapping("/tickets/{id}")
    TicketView updateTicket(@AuthenticationPrincipal UserPrincipal p, @PathVariable UUID id, @Valid @RequestBody TicketUpdate body) {
        return tickets.update(id, body.status(), body.operatorNote(), op(p));
    }

    @GetMapping("/operator-log")
    Page<PlatformAdmin.OperatorAction> operatorLog(@AuthenticationPrincipal UserPrincipal p,
                                                   @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "50") int size) {
        op(p);
        return admin.operatorLog(Math.max(0, page), size(size));
    }
}
