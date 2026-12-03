package com.callforge.lead;

import com.callforge.lead.LeadCommands.CreateLead;
import com.callforge.shared.BadRequestException;
import com.callforge.workspace.Permission;
import com.callforge.workspace.WorkspaceAccess;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Imports leads from tabular data: maps columns, normalizes phone numbers, detects duplicates
 * (against the workspace and within the file) and reports per-row errors.
 */
@Service
public class LeadImporter {

    public record Preview(List<String> headers, List<List<String>> sample, Map<ImportField, Integer> suggestedMapping,
                          int totalRows) {
    }

    public record Options(String source, UUID campaignId, boolean requirePhone) {
    }

    public record RowError(int row, String reason) {
    }

    public record Result(int totalRows, int created, int duplicates, int invalid, List<RowError> errors,
                         List<UUID> leadIds) {
    }

    private final Leads leads;
    private final PhoneNumberRepository phones;
    private final CompanyRepository companies;
    private final ApplicationEventPublisher events;

    private final com.callforge.shared.PlanLimits limits;

    LeadImporter(Leads leads, PhoneNumberRepository phones, CompanyRepository companies, ApplicationEventPublisher events,
                 com.callforge.shared.PlanLimits limits) {
        this.limits = limits;
        this.leads = leads;
        this.phones = phones;
        this.companies = companies;
        this.events = events;
    }

    public Preview preview(WorkspaceAccess access, TabularData data) {
        access.require(Permission.MANAGE_OWN_LEADS);
        return new Preview(data.headers(), data.rows().stream().limit(10).toList(), suggestMapping(data.headers()),
                data.rows().size());
    }

    static Map<ImportField, Integer> suggestMapping(List<String> headers) {
        Map<ImportField, Integer> mapping = new EnumMap<>(ImportField.class);
        for (int i = 0; i < headers.size(); i++) {
            for (ImportField f : ImportField.values()) {
                if (!mapping.containsKey(f) && f.matches(headers.get(i))) {
                    mapping.put(f, i);
                    break;
                }
            }
        }
        return mapping;
    }

    @Transactional
    public Result importRows(WorkspaceAccess access, TabularData data, Map<ImportField, Integer> mapping, Options options) {
        access.require(Permission.MANAGE_OWN_LEADS);
        if (mapping.get(ImportField.COMPANY_NAME) == null) {
            throw new BadRequestException("The company name column must be mapped");
        }
        UUID owner = access.can(Permission.ASSIGN_LEADS) ? null : access.userId();
        String region = access.defaultRegion();
        Set<String> knownPhones = new HashSet<>(phones.findAllE164(access.workspaceId()));
        Set<String> knownNamesWithoutPhone = new HashSet<>(companies.findAllNamesLower(access.workspaceId()));

        List<RowError> errors = new ArrayList<>();
        List<UUID> created = new ArrayList<>();
        int capacity = limits.remainingLeads(access.workspaceId());
        int duplicates = 0, invalid = 0;
        int rowNumber = 1; // header is row 1, as in a spreadsheet
        for (List<String> row : data.rows()) {
            rowNumber++;
            String company = TabularData.cell(row, mapping.get(ImportField.COMPANY_NAME));
            if (company == null) {
                invalid++;
                errors.add(new RowError(rowNumber, "Missing company name"));
                continue;
            }
            String phone = TabularData.cell(row, mapping.get(ImportField.PHONE));
            String phone2 = TabularData.cell(row, mapping.get(ImportField.PHONE_2));
            String e164 = PhoneNumbers.toE164(phone, region).orElse(null);
            String e164b = PhoneNumbers.toE164(phone2, region).orElse(null);
            if (e164 == null && e164b != null) { // promote the valid secondary number
                e164 = e164b; phone = phone2; phone2 = null; e164b = null;
            }
            if (options.requirePhone() && e164 == null) {
                invalid++;
                errors.add(new RowError(rowNumber, phone == null ? "Missing phone number" : "Invalid phone number: " + phone));
                continue;
            }
            boolean duplicate = e164 != null
                    ? knownPhones.contains(e164)
                    : knownNamesWithoutPhone.contains(company.toLowerCase());
            if (duplicate) {
                duplicates++;
                errors.add(new RowError(rowNumber, "Duplicate of an existing lead"));
                continue;
            }
            if (created.size() >= capacity) {
                invalid++;
                errors.add(new RowError(rowNumber, "Plan lead limit reached"));
                continue;
            }
            BigDecimal value = parseAmount(TabularData.cell(row, mapping.get(ImportField.ESTIMATED_VALUE)));
            CreateLead cmd = new CreateLead(truncate(company, 300),
                    truncate(TabularData.cell(row, mapping.get(ImportField.INDUSTRY)), 150), null,
                    truncate(TabularData.cell(row, mapping.get(ImportField.WEBSITE)), 480),
                    truncate(TabularData.cell(row, mapping.get(ImportField.CITY)), 150),
                    countryCode(TabularData.cell(row, mapping.get(ImportField.COUNTRY))),
                    truncate(TabularData.cell(row, mapping.get(ImportField.ADDRESS)), 300),
                    truncate(TabularData.cell(row, mapping.get(ImportField.CONTACT_NAME)), 200),
                    truncate(TabularData.cell(row, mapping.get(ImportField.JOB_TITLE)), 150),
                    validEmail(TabularData.cell(row, mapping.get(ImportField.EMAIL))),
                    phone == null ? null : truncate(phone, 50),
                    options.source(), null, value, owner,
                    TabularData.cell(row, mapping.get(ImportField.NOTES)));
            Lead lead = leads.createInternal(access.workspaceId(), region, cmd, owner);
            if (phone2 != null) {
                phones.save(new PhoneNumber(access.workspaceId(), lead.getCompanyId(), null, truncate(phone2, 50),
                        region, "2", false));
            }
            created.add(lead.getId());
            if (e164 != null) knownPhones.add(e164);
            if (e164b != null) knownPhones.add(e164b);
            knownNamesWithoutPhone.add(company.toLowerCase());
        }
        if (!created.isEmpty()) {
            events.publishEvent(new LeadsImported(access.workspaceId(), access.userId(), options.campaignId(), created));
        }
        return new Result(data.rows().size(), created.size(), duplicates, invalid,
                errors.size() > 1000 ? errors.subList(0, 1000) : errors, created);
    }

    private static String truncate(String s, int max) {
        return s == null || s.length() <= max ? s : s.substring(0, max);
    }

    private static String validEmail(String s) {
        return s != null && s.matches("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$") && s.length() <= 320 ? s : null;
    }

    private static String countryCode(String s) {
        return s != null && s.trim().length() == 2 ? s.trim().toUpperCase() : null;
    }

    static BigDecimal parseAmount(String s) {
        if (s == null) return null;
        String cleaned = s.replaceAll("[^0-9,.-]", "");
        if (cleaned.isEmpty()) return null;
        // "250 000", "250.000" and "250,000" are thousands separators; a final ",xx"/".xx" is a decimal part.
        if (cleaned.matches(".*[.,]\\d{1,2}$")) {
            int sep = Math.max(cleaned.lastIndexOf(','), cleaned.lastIndexOf('.'));
            cleaned = cleaned.substring(0, sep).replaceAll("[.,]", "") + "." + cleaned.substring(sep + 1);
        } else {
            cleaned = cleaned.replaceAll("[.,]", "");
        }
        try {
            BigDecimal v = new BigDecimal(cleaned);
            return v.signum() < 0 ? null : v;
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
