package com.callforge.lead;

import org.jspecify.annotations.Nullable;

import com.callforge.lead.LeadCommands.AddPhone;
import com.callforge.lead.LeadCommands.BulkUpdate;
import com.callforge.lead.LeadCommands.CreateLead;
import com.callforge.lead.LeadCommands.LeadFilter;
import com.callforge.lead.LeadCommands.UpdateLead;
import com.callforge.lead.LeadCommands.UpsertContact;
import com.callforge.lead.LeadViews.ContactView;
import com.callforge.lead.LeadViews.LeadDetails;
import com.callforge.lead.LeadViews.LeadSummary;
import com.callforge.shared.BadRequestException;
import com.callforge.shared.Page;
import com.callforge.workspace.WorkspaceAccess;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.EnumMap;
import java.util.Map;
import java.util.UUID;

@Tag(name = "Leads")
@RestController
@RequestMapping("/api/v1/leads")
class LeadController {

    private final Leads leads;
    private final LeadImporter importer;

    LeadController(Leads leads, LeadImporter importer) {
        this.leads = leads;
        this.importer = importer;
    }

    @GetMapping
    Page<LeadSummary> list(WorkspaceAccess access,
                           @RequestParam(required = false) String q,
                           @RequestParam(required = false) LeadStatus status,
                           @RequestParam(required = false) UUID ownerId,
                           @RequestParam(required = false) Boolean unassigned,
                           @RequestParam(defaultValue = "false") boolean archived,
                           @RequestParam(defaultValue = "createdAt") String sort,
                           @RequestParam(defaultValue = "desc") String dir,
                           @RequestParam(defaultValue = "0") int page,
                           @RequestParam(defaultValue = "50") int size) {
        return leads.search(access, new LeadFilter(q, status, ownerId, unassigned, archived, sort,
                "asc".equalsIgnoreCase(dir)), page, size);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    LeadDetails create(WorkspaceAccess access, @Valid @RequestBody CreateLead body) {
        return leads.create(access, body);
    }

    @GetMapping("/{id}")
    LeadDetails get(WorkspaceAccess access, @PathVariable UUID id) {
        return leads.get(access, id);
    }

    @PatchMapping("/{id}")
    LeadDetails update(WorkspaceAccess access, @PathVariable UUID id, @Valid @RequestBody UpdateLead body) {
        return leads.update(access, id, body);
    }

    record NotesRequest(@Nullable String notes) {
    }

    @PutMapping("/{id}/notes")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void notes(WorkspaceAccess access, @PathVariable UUID id, @RequestBody NotesRequest body) {
        leads.updateNotes(access, id, body.notes());
    }

    @PostMapping("/{id}/contacts")
    @ResponseStatus(HttpStatus.CREATED)
    ContactView addContact(WorkspaceAccess access, @PathVariable UUID id, @Valid @RequestBody UpsertContact body) {
        return leads.addContact(access, id, body);
    }

    @PutMapping("/{id}/contacts/{contactId}")
    ContactView updateContact(WorkspaceAccess access, @PathVariable UUID id, @PathVariable UUID contactId,
                              @Valid @RequestBody UpsertContact body) {
        return leads.updateContact(access, id, contactId, body);
    }

    @PostMapping("/{id}/phones")
    @ResponseStatus(HttpStatus.CREATED)
    LeadDetails addPhone(WorkspaceAccess access, @PathVariable UUID id, @Valid @RequestBody AddPhone body) {
        return leads.addPhone(access, id, body);
    }

    record BulkResult(int updated) {
    }

    @PostMapping("/bulk")
    BulkResult bulk(WorkspaceAccess access, @RequestBody BulkUpdate body) {
        return new BulkResult(leads.bulkUpdate(access, body));
    }

    // ------------------------------------------------------------------ import

    @PostMapping(path = "/import/preview", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    LeadImporter.Preview preview(WorkspaceAccess access,
                                 @RequestPart(required = false) MultipartFile file,
                                 @RequestPart(required = false) String pasted) throws IOException {
        return importer.preview(access, read(file, pasted));
    }

    /**
     * @param mapping JSON-like "FIELD=columnIndex" pairs separated by commas, e.g. {@code COMPANY_NAME=0,PHONE=2}
     */
    @PostMapping(path = "/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    LeadImporter.Result importLeads(WorkspaceAccess access,
                                    @RequestPart(required = false) MultipartFile file,
                                    @RequestPart(required = false) String pasted,
                                    @RequestPart String mapping,
                                    @RequestPart(required = false) String source,
                                    @RequestPart(required = false) String campaignId,
                                    @RequestPart(required = false) String requirePhone) throws IOException {
        TabularData data = read(file, pasted);
        UUID campaign = campaignId == null || campaignId.isBlank() ? null : UUID.fromString(campaignId.trim());
        String src = source != null && !source.isBlank() ? source
                : file != null ? file.getOriginalFilename() : "Pasted data";
        return importer.importRows(access, data, parseMapping(mapping),
                new LeadImporter.Options(src, campaign, !"false".equalsIgnoreCase(requirePhone)));
    }

    private static TabularData read(MultipartFile file, String pasted) throws IOException {
        if (file != null && !file.isEmpty()) {
            return TabularData.parse(file.getOriginalFilename(), file.getInputStream());
        }
        if (pasted != null && !pasted.isBlank()) return TabularData.parseText(pasted);
        throw new BadRequestException("Upload a file or paste tabular data");
    }

    static Map<ImportField, Integer> parseMapping(String mapping) {
        Map<ImportField, Integer> result = new EnumMap<>(ImportField.class);
        for (String pair : mapping.split(",")) {
            if (pair.isBlank()) continue;
            String[] kv = pair.split("=");
            if (kv.length != 2) throw new BadRequestException("Malformed mapping: " + pair);
            try {
                result.put(ImportField.valueOf(kv[0].trim()), Integer.parseInt(kv[1].trim()));
            } catch (IllegalArgumentException e) {
                throw new BadRequestException("Malformed mapping: " + pair);
            }
        }
        return result;
    }
}
