package com.callforge.lead;

import com.callforge.lead.LeadCommands.AddPhone;
import com.callforge.lead.LeadCommands.BulkUpdate;
import com.callforge.lead.LeadCommands.CallResult;
import com.callforge.lead.LeadCommands.CreateLead;
import com.callforge.lead.LeadCommands.LeadFilter;
import com.callforge.lead.LeadCommands.UpdateLead;
import com.callforge.lead.LeadCommands.UpsertContact;
import com.callforge.lead.LeadViews.CompanyView;
import com.callforge.lead.LeadViews.ContactView;
import com.callforge.lead.LeadViews.LeadDetails;
import com.callforge.lead.LeadViews.LeadSummary;
import com.callforge.lead.LeadViews.PhoneView;
import com.callforge.shared.BadRequestException;
import com.callforge.shared.ForbiddenException;
import com.callforge.shared.NotFoundException;
import com.callforge.shared.Page;
import com.callforge.workspace.Permission;
import com.callforge.workspace.WorkspaceAccess;
import com.callforge.workspace.Workspaces;
import org.jspecify.annotations.Nullable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** Public API of the lead module. */
@Service
@Transactional(readOnly = true)
public class Leads {

    private final CompanyRepository companies;
    private final ContactRepository contacts;
    private final PhoneNumberRepository phones;
    private final LeadRepository leads;
    private final LeadStatusChangeRepository statusHistory;
    private final SuppressionRepository suppression;
    private final LeadQueries queries;
    private final Workspaces workspaces;
    private final ApplicationEventPublisher events;
    private final com.callforge.shared.PlanLimits limits;

    Leads(CompanyRepository companies, ContactRepository contacts, PhoneNumberRepository phones,
          LeadRepository leads, LeadStatusChangeRepository statusHistory, SuppressionRepository suppression,
          LeadQueries queries, Workspaces workspaces, ApplicationEventPublisher events,
          com.callforge.shared.PlanLimits limits) {
        this.events = events;
        this.limits = limits;
        this.companies = companies;
        this.contacts = contacts;
        this.phones = phones;
        this.leads = leads;
        this.statusHistory = statusHistory;
        this.suppression = suppression;
        this.queries = queries;
        this.workspaces = workspaces;
    }

    // ------------------------------------------------------------------ queries

    public Page<LeadSummary> search(WorkspaceAccess access, LeadFilter filter, int page, int size) {
        access.require(Permission.VIEW_DATA);
        return queries.search(access.workspaceId(), filter, Math.max(page, 0), Math.clamp(size, 1, 200));
    }

    public LeadDetails get(WorkspaceAccess access, UUID leadId) {
        access.require(Permission.VIEW_DATA);
        return details(access.workspaceId(), leadId);
    }

    /** Lead card for modules that already verified workspace access (e.g. the calling engine). */
    public LeadDetails details(UUID workspaceId, UUID leadId) {
        Lead lead = load(workspaceId, leadId);
        Company company = companies.findByIdAndWorkspaceId(lead.getCompanyId(), workspaceId).orElseThrow();
        List<ContactView> contactViews = contacts.findByCompanyIdOrderByCreatedAt(company.getId()).stream()
                .map(c -> new ContactView(c.getId(), c.getFullName(), c.getJobTitle(), c.getEmail(), c.isDecisionMaker()))
                .toList();
        List<PhoneView> phoneViews = phones.findByCompanyIdOrderByPrimaryDescCreatedAtAsc(company.getId()).stream()
                .map(p -> new PhoneView(p.getId(), p.getContactId(), p.getE164(),
                        p.getE164() != null ? PhoneNumbers.format(p.getE164()) : p.getRawValue(),
                        p.getRawValue(), p.getLabel(), p.isPrimary(), p.isValid(),
                        p.getE164() != null && suppression.existsByWorkspaceIdAndE164(workspaceId, p.getE164())))
                .toList();
        return new LeadDetails(lead.getId(), lead.getStatus(), lead.getPriority(), lead.getOwnerId(),
                lead.getEstimatedValue(), lead.getSource(), lead.isDoNotContact(), lead.getNotes(),
                lead.getNextContactAt(), lead.getLastContactedAt(), lead.getArchivedAt(), lead.getCreatedAt(),
                lead.getVersion(), lead.getPrimaryContactId(),
                new CompanyView(company.getId(), company.getName(), company.getIndustry(), company.getSize(),
                        company.getWebsite(), company.getCity(), company.getCountry(), company.getAddressLine()),
                contactViews, phoneViews);
    }

    /** Company names keyed by lead id, for modules that display leads in lists (pipeline, proposals). */
    public java.util.Map<UUID, String> companyNames(UUID workspaceId, java.util.Collection<UUID> leadIds) {
        if (leadIds.isEmpty()) return java.util.Map.of();
        java.util.Map<UUID, String> names = new java.util.HashMap<>();
        for (Object[] row : leads.companyNames(workspaceId, leadIds)) names.put((UUID) row[0], (String) row[1]);
        return names;
    }

    /** Sets a lead's status on behalf of another module (e.g. a won deal), recording history. */
    @Transactional
    public void markStatus(UUID workspaceId, UUID leadId, LeadStatus status, UUID userId) {
        Lead lead = load(workspaceId, leadId);
        recordStatus(lead, status, userId);
        lead.touch();
    }

    public boolean exists(UUID workspaceId, UUID leadId) {
        return leads.findByIdAndWorkspaceId(leadId, workspaceId).isPresent();
    }

    /** Keeps only the ids that belong to the workspace. */
    public List<UUID> filterExisting(UUID workspaceId, List<UUID> leadIds) {
        return leads.findByWorkspaceIdAndIdIn(workspaceId, leadIds).stream().map(Lead::getId).toList();
    }

    public List<UUID> idsMatching(WorkspaceAccess access, LeadFilter filter) {
        access.require(Permission.VIEW_DATA);
        return queries.ids(access.workspaceId(), filter);
    }

    // ------------------------------------------------------------------ commands

    @Transactional
    public LeadDetails create(WorkspaceAccess access, CreateLead cmd) {
        access.require(Permission.MANAGE_OWN_LEADS);
        limits.requireLeadCapacity(access.workspaceId(), 1);
        UUID ownerId = resolveOwner(access, cmd.ownerId());
        Lead lead = createInternal(access.workspaceId(), access.defaultRegion(), cmd, ownerId);
        announceAssignment(access, ownerId, List.of(lead), cmd.companyName());
        return details(access.workspaceId(), lead.getId());
    }

    /** Creates company, optional contact, optional phone and the lead. No permission checks. */
    Lead createInternal(UUID workspaceId, String region, CreateLead cmd, UUID ownerId) {
        Company company = new Company(workspaceId, cmd.companyName());
        company.update(cmd.companyName(), cmd.industry(), cmd.size(), cmd.website(), cmd.city(),
                cmd.country() == null ? null : cmd.country(), cmd.addressLine());
        companies.save(company);

        Lead lead = new Lead(workspaceId, company.getId(), cmd.source());
        UUID contactId = null;
        if (cmd.contactName() != null && !cmd.contactName().isBlank()) {
            Contact contact = new Contact(workspaceId, company.getId(), cmd.contactName());
            contact.update(cmd.contactName(), cmd.jobTitle(), cmd.email(), false);
            contacts.save(contact);
            contactId = contact.getId();
            lead.setPrimaryContactId(contactId);
        }
        if (cmd.phone() != null && !cmd.phone().isBlank()) {
            phones.save(new PhoneNumber(workspaceId, company.getId(), contactId, cmd.phone(), region, null, true));
        }
        if (cmd.priority() != null) lead.setPriority(cmd.priority());
        lead.setEstimatedValue(cmd.estimatedValue());
        lead.setNotes(cmd.notes());
        lead.setOwnerId(ownerId);
        return leads.save(lead);
    }

    @Transactional
    public LeadDetails update(WorkspaceAccess access, UUID leadId, UpdateLead cmd) {
        Lead lead = loadEditable(access, leadId);
        Company company = companies.findByIdAndWorkspaceId(lead.getCompanyId(), access.workspaceId()).orElseThrow();
        company.update(cmd.companyName(), cmd.industry(), cmd.size(), cmd.website(), cmd.city(), cmd.country(),
                cmd.addressLine());
        if (!Objects.equals(cmd.ownerId(), lead.getOwnerId())) {
            lead.setOwnerId(resolveOwner(access, cmd.ownerId()));
            announceAssignment(access, lead.getOwnerId(), List.of(lead), cmd.companyName());
        }
        recordStatus(lead, cmd.status(), access.userId());
        lead.setPriority(cmd.priority());
        lead.setEstimatedValue(cmd.estimatedValue());
        lead.setSource(cmd.source());
        lead.setDoNotContact(cmd.doNotContact());
        lead.setNotes(cmd.notes());
        lead.setNextContactAt(cmd.nextContactAt());
        lead.touch();
        return details(access.workspaceId(), leadId);
    }

    /** Auto-saved call notes from the calling screen. */
    @Transactional
    public void updateNotes(WorkspaceAccess access, UUID leadId, String notes) {
        access.require(Permission.MAKE_CALLS);
        Lead lead = load(access.workspaceId(), leadId);
        lead.setNotes(notes);
        lead.touch();
    }

    @Transactional
    public ContactView addContact(WorkspaceAccess access, UUID leadId, UpsertContact cmd) {
        Lead lead = loadEditable(access, leadId);
        Contact contact = new Contact(access.workspaceId(), lead.getCompanyId(), cmd.fullName());
        contact.update(cmd.fullName(), cmd.jobTitle(), cmd.email(), cmd.decisionMaker());
        contacts.save(contact);
        if (cmd.primary() || lead.getPrimaryContactId() == null) {
            lead.setPrimaryContactId(contact.getId());
        }
        return new ContactView(contact.getId(), contact.getFullName(), contact.getJobTitle(), contact.getEmail(),
                contact.isDecisionMaker());
    }

    @Transactional
    public ContactView updateContact(WorkspaceAccess access, UUID leadId, UUID contactId, UpsertContact cmd) {
        Lead lead = loadEditable(access, leadId);
        Contact contact = contacts.findByIdAndCompanyId(contactId, lead.getCompanyId())
                .orElseThrow(() -> new NotFoundException("Contact", contactId));
        contact.update(cmd.fullName(), cmd.jobTitle(), cmd.email(), cmd.decisionMaker());
        if (cmd.primary()) lead.setPrimaryContactId(contact.getId());
        return new ContactView(contact.getId(), contact.getFullName(), contact.getJobTitle(), contact.getEmail(),
                contact.isDecisionMaker());
    }

    @Transactional
    public LeadDetails addPhone(WorkspaceAccess access, UUID leadId, AddPhone cmd) {
        Lead lead = loadEditable(access, leadId);
        if (cmd.contactId() != null) {
            contacts.findByIdAndCompanyId(cmd.contactId(), lead.getCompanyId())
                    .orElseThrow(() -> new NotFoundException("Contact", cmd.contactId()));
        }
        List<PhoneNumber> existing = phones.findByCompanyIdOrderByPrimaryDescCreatedAtAsc(lead.getCompanyId());
        boolean primary = cmd.primary() || existing.stream().noneMatch(PhoneNumber::isPrimary);
        if (primary) existing.forEach(p -> p.setPrimary(false));
        phones.save(new PhoneNumber(access.workspaceId(), lead.getCompanyId(), cmd.contactId(), cmd.value(),
                access.defaultRegion(), cmd.label(), primary));
        return details(access.workspaceId(), leadId);
    }

    @Transactional
    public int bulkUpdate(WorkspaceAccess access, BulkUpdate cmd) {
        if (cmd.leadIds() == null || cmd.leadIds().isEmpty()) return 0;
        if (cmd.leadIds().size() > 5000) throw new BadRequestException("At most 5000 leads per bulk operation");
        List<Lead> found = leads.findByWorkspaceIdAndIdIn(access.workspaceId(), cmd.leadIds());
        switch (cmd.action()) {
            case ASSIGN -> {
                access.require(Permission.ASSIGN_LEADS);
                UUID owner = resolveOwner(access, cmd.ownerId());
                List<Lead> changed = found.stream().filter(l -> !Objects.equals(owner, l.getOwnerId())).toList();
                changed.forEach(l -> l.setOwnerId(owner));
                announceAssignment(access, owner, changed, null);
            }
            case SET_STATUS -> {
                if (cmd.status() == null) throw new BadRequestException("status is required");
                found.forEach(l -> requireEditable(access, l));
                found.forEach(l -> recordStatus(l, cmd.status(), access.userId()));
            }
            case SET_PRIORITY -> {
                if (cmd.priority() == null) throw new BadRequestException("priority is required");
                found.forEach(l -> requireEditable(access, l));
                found.forEach(l -> { l.setPriority(cmd.priority()); l.touch(); });
            }
            case ARCHIVE -> {
                access.require(Permission.MANAGE_ALL_LEADS);
                found.forEach(Lead::archive);
            }
            case UNARCHIVE -> {
                access.require(Permission.MANAGE_ALL_LEADS);
                found.forEach(Lead::unarchive);
            }
        }
        return found.size();
    }

    private void announceAssignment(WorkspaceAccess access, @Nullable UUID ownerId, List<Lead> changed, @Nullable String companyName) {
        if (ownerId == null || ownerId.equals(access.userId()) || changed.isEmpty()) return;
        boolean single = changed.size() == 1;
        events.publishEvent(new LeadsAssigned(access.workspaceId(), ownerId, access.userId(), changed.size(),
                single ? changed.getFirst().getId() : null, single ? companyName : null));
    }

    /** Applies the effects of a completed call to the lead. Called by the calling module. */
    @Transactional
    public void applyCallResult(CallResult result) {
        Lead lead = load(result.workspaceId(), result.leadId());
        lead.setLastContactedAt(result.calledAt());
        LeadStatus target = result.newStatus();
        if (target == null && lead.getStatus() == LeadStatus.NEW) {
            target = result.reachedContact() ? LeadStatus.CONTACTED : LeadStatus.ATTEMPTED;
        }
        recordStatus(lead, target, result.userId());
        if (result.nextContactAt() != null) lead.setNextContactAt(result.nextContactAt());
        if (result.dialedE164() != null) {
            if (result.suppress()) {
                suppression.insertIfAbsent(com.callforge.shared.Ids.newId(), result.workspaceId(), result.dialedE164(),
                        "Call outcome: do not contact", result.userId());
            }
            if (result.invalidNumber()) {
                phones.findByE164(result.workspaceId(), result.dialedE164()).stream()
                        .filter(p -> p.getCompanyId().equals(lead.getCompanyId()))
                        .forEach(PhoneNumber::markInvalid);
            }
        }
        if (result.suppress()) lead.setDoNotContact(true);
        lead.touch();
    }

    public boolean isSuppressed(UUID workspaceId, String e164) {
        return e164 != null && suppression.existsByWorkspaceIdAndE164(workspaceId, e164);
    }

    // ------------------------------------------------------------------ helpers

    private void recordStatus(Lead lead, LeadStatus status, UUID userId) {
        LeadStatus previous = lead.changeStatus(status);
        if (previous != null) {
            statusHistory.save(new LeadStatusChange(lead.getWorkspaceId(), lead.getId(), previous, status, userId));
        }
    }

    private Lead load(UUID workspaceId, UUID leadId) {
        return leads.findByIdAndWorkspaceId(leadId, workspaceId).orElseThrow(() -> new NotFoundException("Lead", leadId));
    }

    private Lead loadEditable(WorkspaceAccess access, UUID leadId) {
        Lead lead = load(access.workspaceId(), leadId);
        requireEditable(access, lead);
        return lead;
    }

    /** Managers edit every lead; sales reps edit their own and unassigned leads. */
    private static void requireEditable(WorkspaceAccess access, Lead lead) {
        if (access.can(Permission.MANAGE_ALL_LEADS)) return;
        access.require(Permission.MANAGE_OWN_LEADS);
        if (lead.getOwnerId() != null && !lead.getOwnerId().equals(access.userId())) {
            throw new ForbiddenException("This lead is assigned to another sales rep");
        }
    }

    private UUID resolveOwner(WorkspaceAccess access, UUID requestedOwner) {
        if (requestedOwner == null) {
            return access.can(Permission.ASSIGN_LEADS) ? null : access.userId();
        }
        if (!requestedOwner.equals(access.userId())) access.require(Permission.ASSIGN_LEADS);
        if (!workspaces.isMember(access.workspaceId(), requestedOwner)) {
            throw new BadRequestException("Owner is not a member of this workspace");
        }
        return requestedOwner;
    }
}
