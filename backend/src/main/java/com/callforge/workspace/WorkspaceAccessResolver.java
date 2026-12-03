package com.callforge.workspace;

import com.callforge.shared.BadRequestException;
import com.callforge.shared.ForbiddenException;
import com.callforge.shared.TenantContext;
import com.callforge.shared.UserPrincipal;
import org.springframework.core.MethodParameter;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

import java.util.UUID;

/** Resolves {@link WorkspaceAccess} controller parameters, enforcing workspace membership. */
@Component
class WorkspaceAccessResolver implements HandlerMethodArgumentResolver {

    private final Workspaces workspaces;

    WorkspaceAccessResolver(Workspaces workspaces) {
        this.workspaces = workspaces;
    }

    @Override
    public boolean supportsParameter(MethodParameter parameter) {
        return parameter.getParameterType().equals(WorkspaceAccess.class);
    }

    @Override
    public Object resolveArgument(MethodParameter parameter, ModelAndViewContainer mav, NativeWebRequest request,
                                  WebDataBinderFactory binderFactory) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof UserPrincipal user)) {
            throw new ForbiddenException("Not authenticated");
        }
        String header = request.getHeader(WorkspaceAccess.HEADER);
        if (header == null || header.isBlank()) {
            throw new BadRequestException("Missing " + WorkspaceAccess.HEADER + " header");
        }
        UUID workspaceId;
        try {
            workspaceId = UUID.fromString(header.trim());
        } catch (IllegalArgumentException e) {
            throw new BadRequestException("Malformed " + WorkspaceAccess.HEADER + " header");
        }
        // Same response for "does not exist" and "not a member" to avoid leaking workspace ids.
        WorkspaceAccess access = workspaces.access(workspaceId, user.id())
                .orElseThrow(() -> new ForbiddenException("No access to this workspace"));
        if (workspaces.isSuspended(workspaceId)) {
            throw new ForbiddenException("workspace-suspended",
                    "This workspace has been suspended. Contact support for details.");
        }
        // From here on, database connections of this request are confined to the workspace (RLS).
        TenantContext.set(access.workspaceId());
        return access;
    }
}
