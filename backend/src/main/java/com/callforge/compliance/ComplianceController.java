package com.callforge.compliance;

import com.callforge.shared.Page;
import com.callforge.shared.TenantContext;
import com.callforge.shared.UserPrincipal;
import com.callforge.workspace.WorkspaceAccess;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

import java.time.LocalDate;
import java.util.List;

@Tag(name = "Compliance")
@RestController
@RequestMapping("/api/v1")
class ComplianceController {

    private final AuditLog audit;
    private final WorkspaceExport export;

    ComplianceController(AuditLog audit, WorkspaceExport export) {
        this.audit = audit;
        this.export = export;
    }

    @GetMapping("/audit-events")
    Page<AuditLog.AuditEntry> auditEvents(WorkspaceAccess access, @RequestParam(required = false) @Nullable String action,
                                          @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "50") int size) {
        return audit.forWorkspace(access, action, Math.max(0, page), Math.clamp(size, 1, 200));
    }

    @GetMapping("/me/security-events")
    List<AuditLog.AuditEntry> securityEvents(@AuthenticationPrincipal UserPrincipal user) {
        return audit.forAccount(user.id(), 30);
    }

    @GetMapping(value = "/workspace/export", produces = "application/zip")
    ResponseEntity<StreamingResponseBody> export(WorkspaceAccess access) {
        export.authorize(access); // fail with 403 before the response is committed
        // Streams on another thread: carry the tenant context over so RLS still applies.
        StreamingResponseBody body = out -> TenantContext.callAs(access.workspaceId(), () -> {
            export.write(access, out);
            return null;
        });
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"callforge-export-" + LocalDate.now() + ".zip\"")
                .contentType(MediaType.parseMediaType("application/zip"))
                .body(body);
    }
}
