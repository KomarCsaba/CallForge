package com.callforge.compliance;

import com.callforge.shared.AuditEvent;
import com.callforge.workspace.Permission;
import com.callforge.workspace.WorkspaceAccess;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * A complete copy of a workspace's business data as CSV files in one ZIP: for backups, moving to
 * another tool, or answering a data-subject request. Capability tokens are left out.
 */
@Service
public class WorkspaceExport {

    /** File name → query; every query is filtered by workspace (and RLS confines it as well). */
    static final Map<String, String> FILES = new LinkedHashMap<>();

    static {
        FILES.put("companies.csv", "select id, name, industry, size_category, website, city, country, address_line, created_at from companies");
        FILES.put("contacts.csv", "select id, company_id, full_name, job_title, email, is_decision_maker, created_at from contacts");
        FILES.put("phone_numbers.csv", "select id, company_id, contact_id, e164, raw_value, label, is_primary, is_valid from phone_numbers");
        FILES.put("leads.csv", "select id, company_id, primary_contact_id, owner_id, status, priority, estimated_value, source, do_not_contact, notes, next_contact_at, last_contacted_at, archived_at, created_at from leads");
        FILES.put("campaigns.csv", "select id, name, description, offer_name, offer_value, status, call_goal, daily_call_goal, revenue_goal, max_attempts, retry_delay_business_days, created_at from campaigns");
        FILES.put("calls.csv", "select c.id, c.campaign_id, c.lead_id, c.user_id, c.phone_e164, c.mode, c.started_at, c.ended_at, c.duration_seconds, o.code as outcome, c.notes from calls c left join call_outcomes o on o.id = c.outcome_id");
        FILES.put("tasks.csv", "select id, lead_id, assigned_to, type, title, due_at, completed_at, source_call_id, created_at from tasks");
        FILES.put("deals.csv", "select id, pipeline_id, stage_id, lead_id, owner_id, title, value, currency, probability, expected_close_date, status, won_at, lost_at, lost_reason, collected_revenue, created_at from deals");
        FILES.put("proposals.csv", "select id, number, lead_id, deal_id, title, status, currency, net_total, gross_total, current_version, sent_at, viewed_at, decided_at, decided_version, decision_name, created_at from proposals");
        FILES.put("suppression_entries.csv", "select * from suppression_entries");
        FILES.put("audit_log.csv", "select id, actor_id, action, entity_type, entity_id, detail, ip, created_at from audit_events");
    }

    private final JdbcClient jdbc;
    private final ApplicationEventPublisher events;

    WorkspaceExport(JdbcClient jdbc, ApplicationEventPublisher events) {
        this.jdbc = jdbc;
        this.events = events;
    }

    @Transactional(readOnly = true)
    public void authorize(WorkspaceAccess access) {
        access.require(Permission.MANAGE_WORKSPACE);
    }

    @Transactional
    public void write(WorkspaceAccess access, OutputStream out) {
        access.require(Permission.MANAGE_WORKSPACE);
        events.publishEvent(AuditEvent.workspace(access.workspaceId(), access.userId(), "workspace.exported",
                "workspace", access.workspaceId(), Map.of()));
        try (ZipOutputStream zip = new ZipOutputStream(out, StandardCharsets.UTF_8)) {
            Writer writer = new OutputStreamWriter(zip, StandardCharsets.UTF_8);
            for (Map.Entry<String, String> file : FILES.entrySet()) {
                zip.putNextEntry(new ZipEntry(file.getKey()));
                writer.write('﻿'); // BOM, so Excel opens UTF-8 correctly
                String filtered = file.getValue().contains(" c left join ")
                        ? file.getValue() + " where c.workspace_id = ?"
                        : file.getValue() + " where workspace_id = ?";
                jdbc.sql(filtered).param(access.workspaceId()).query((org.springframework.jdbc.core.ResultSetExtractor<Boolean>) rs -> {
                    writeCsv(rs, writer);
                    return true;
                });
                writer.flush();
                zip.closeEntry();
            }
            zip.putNextEntry(new ZipEntry("README.txt"));
            writer.write("CallForge workspace export\nWorkspace: " + access.workspaceId() + "\nCreated: " + Instant.now()
                    + "\nFiles are UTF-8 CSV with a header row. Identifiers link the files together.\n");
            writer.flush();
            zip.closeEntry();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static void writeCsv(ResultSet rs, Writer w) throws SQLException {
        try {
            ResultSetMetaData meta = rs.getMetaData();
            int n = meta.getColumnCount();
            for (int i = 1; i <= n; i++) {
                if (i > 1) w.write(',');
                w.write(escape(meta.getColumnLabel(i)));
            }
            w.write("\r\n");
            while (rs.next()) {
                for (int i = 1; i <= n; i++) {
                    if (i > 1) w.write(',');
                    Object v = rs.getObject(i);
                    w.write(v == null ? "" : escape(v.toString()));
                }
                w.write("\r\n");
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** RFC 4180 quoting, plus a leading apostrophe against spreadsheet formula injection. */
    static String escape(String value) {
        String v = value;
        if (!v.isEmpty() && "=+-@\t\r".indexOf(v.charAt(0)) >= 0 && !v.matches("[+-]?\\d[\\d.]*")) v = "'" + v;
        if (v.contains(",") || v.contains("\"") || v.contains("\n") || v.contains("\r")) {
            v = "\"" + v.replace("\"", "\"\"") + "\"";
        }
        return v;
    }
}
