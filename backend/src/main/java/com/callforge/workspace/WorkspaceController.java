package com.callforge.workspace;

import org.jspecify.annotations.Nullable;

import com.callforge.identity.PlatformOperators;
import com.callforge.identity.SessionLogin;
import com.callforge.identity.UserAccounts;
import com.callforge.identity.UserSummary;
import com.callforge.shared.UserPrincipal;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@Tag(name = "Workspace")
@RestController
@RequestMapping("/api/v1")
class WorkspaceController {

    private final Workspaces workspaces;
    private final UserAccounts users;
    private final SessionLogin sessionLogin;
    private final PlatformOperators operators;

    WorkspaceController(Workspaces workspaces, UserAccounts users, SessionLogin sessionLogin, PlatformOperators operators) {
        this.operators = operators;
        this.workspaces = workspaces;
        this.users = users;
        this.sessionLogin = sessionLogin;
    }

    record SignupRequest(@NotBlank @Email String email,
                         @NotBlank @Size(min = 10, max = 128) String password,
                         @NotBlank @Size(max = 200) String fullName,
                         @NotBlank @Size(max = 200) String workspaceName,
                         @Nullable String locale) {
    }

    record MeResponse(UserSummary user, List<WorkspaceSummary> workspaces, boolean platformOperator) {
    }

    /** Creates the user, their first workspace and logs them in, atomically. */
    @PostMapping("/signup")
    @ResponseStatus(HttpStatus.CREATED)
    MeResponse signup(@Valid @RequestBody SignupRequest body, HttpServletRequest request, HttpServletResponse response) {
        Workspaces.Signup result = workspaces.signup(body.email(), body.password(), body.fullName(),
                body.workspaceName(), body.locale());
        sessionLogin.login(result.user(), request, response);
        return new MeResponse(result.user(), List.of(result.workspace()), operators.isOperator(result.user().email()));
    }

    @GetMapping("/me")
    MeResponse me(@AuthenticationPrincipal UserPrincipal principal) {
        UserSummary user = users.findById(principal.id()).orElseThrow();
        return new MeResponse(user, workspaces.forUser(principal.id()), operators.isOperator(user.email()));
    }

    record ProfileRequest(@NotBlank @Size(max = 200) String fullName, @NotBlank String locale) {
    }

    @PatchMapping("/me")
    UserSummary updateProfile(@AuthenticationPrincipal UserPrincipal principal, @Valid @RequestBody ProfileRequest body) {
        return users.updateProfile(principal.id(), body.fullName(), body.locale());
    }

    record CreateWorkspaceRequest(@NotBlank @Size(max = 200) String name, @NotBlank String defaultRegion,
                                  @NotBlank String currency, @NotBlank String timezone) {
    }

    @PostMapping("/workspaces")
    @ResponseStatus(HttpStatus.CREATED)
    WorkspaceSummary createWorkspace(@AuthenticationPrincipal UserPrincipal principal,
                                     @Valid @RequestBody CreateWorkspaceRequest body) {
        UserSummary user = users.findById(principal.id()).orElseThrow();
        return workspaces.create(body.name(), user.id(), body.defaultRegion(), body.currency(), body.timezone(), user.locale());
    }

    @PatchMapping("/workspace")
    WorkspaceSummary updateWorkspace(WorkspaceAccess access, @Valid @RequestBody CreateWorkspaceRequest body) {
        return workspaces.update(access, body.name(), body.defaultRegion(), body.currency(), body.timezone());
    }

    @GetMapping("/workspace/members")
    List<MemberSummary> members(WorkspaceAccess access) {
        return workspaces.members(access.workspaceId());
    }

    record AddMemberRequest(@NotBlank @Email String email, @NotNull WorkspaceRole role) {
    }

    @PostMapping("/workspace/members")
    @ResponseStatus(HttpStatus.CREATED)
    MemberSummary addMember(WorkspaceAccess access, @Valid @RequestBody AddMemberRequest body) {
        return workspaces.addMember(access, body.email(), body.role());
    }

    record UpdateMemberRequest(@Nullable WorkspaceRole role, @Min(0) @Nullable Integer dailyCallGoal) {
    }

    @PatchMapping("/workspace/members/{userId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void updateMember(WorkspaceAccess access, @PathVariable UUID userId, @Valid @RequestBody UpdateMemberRequest body) {
        workspaces.updateMember(access, userId, body.role(), body.dailyCallGoal());
    }

    @DeleteMapping("/workspace/members/{userId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void removeMember(WorkspaceAccess access, @PathVariable UUID userId) {
        workspaces.removeMember(access, userId);
    }
}
