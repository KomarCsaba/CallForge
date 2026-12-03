package com.callforge.compliance;

import com.callforge.shared.TenantContext;
import com.callforge.support.Fixtures;
import com.callforge.support.IntegrationTest;
import com.callforge.workspace.WorkspaceAccess;
import com.callforge.workspace.WorkspaceRole;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ComplianceIntegrationTest extends IntegrationTest {

    @Autowired Fixtures fixtures;
    @Autowired AuditLog audit;
    @Autowired WorkspaceExport export;
    @Autowired JdbcClient jdbc;
    @Autowired TransactionTemplate tx;

    @Test
    void memberChangesAreAudited() {
        WorkspaceAccess owner = fixtures.newWorkspace();
        fixtures.addMember(owner, WorkspaceRole.SALES_REP);
        var page = audit.forWorkspace(owner, "member.", 0, 20);
        assertThat(page.items()).extracting(AuditLog.AuditEntry::action).containsExactly("member.added");
        assertThat(page.items().getFirst().actorName()).isEqualTo("Owner");
        assertThat(page.items().getFirst().detail()).contains("SALES_REP");

        WorkspaceAccess rep = fixtures.addMember(owner, WorkspaceRole.SALES_REP);
        assertThatThrownBy(() -> audit.forWorkspace(rep, null, 0, 20))
                .isInstanceOf(com.callforge.shared.ForbiddenException.class);
    }

    @Test
    void rowLevelSecurityConfinesTenantConnectionsToTheirWorkspace() {
        WorkspaceAccess alice = fixtures.newWorkspace();
        WorkspaceAccess mallory = fixtures.newWorkspace();
        fixtures.lead(alice, "Alice Kft.", "+36301112222");
        fixtures.lead(mallory, "Mallory Kft.", "+36303334444");

        // A query that "forgets" its workspace filter still only sees the tenant's rows.
        List<String> seen = TenantContext.callAs(mallory.workspaceId(), () -> tx.execute(s ->
                jdbc.sql("select name from companies").query(String.class).list()));
        assertThat(seen).containsExactly("Mallory Kft.");

        // Writing into another workspace is refused by the policy.
        assertThatThrownBy(() -> TenantContext.callAs(mallory.workspaceId(), () -> tx.execute(s ->
                jdbc.sql("update companies set name = 'pwned' where workspace_id = ?").param(alice.workspaceId()).update()
                        + jdbc.sql("insert into companies (id, workspace_id, name, created_at, updated_at) values (gen_random_uuid(), ?, 'x', now(), now())")
                        .param(alice.workspaceId()).update())))
                .rootCause().hasMessageContaining("row-level security");
        assertThat(jdbc.sql("select count(*) from companies where name = 'pwned'").query(Integer.class).single()).isZero();

        // System context (no tenant) is unrestricted, e.g. for background jobs.
        assertThat(jdbc.sql("select count(*) from companies where workspace_id in (?, ?)")
                .param(alice.workspaceId()).param(mallory.workspaceId()).query(Integer.class).single()).isEqualTo(2);
    }

    @Test
    void everyTenantTableHasRowLevelSecurity() {
        List<String> unprotected = jdbc.sql("""
                        select c.relname from pg_class c
                        join pg_attribute a on a.attrelid = c.oid and a.attname = 'workspace_id' and not a.attisdropped
                        join pg_namespace n on n.oid = c.relnamespace and n.nspname = 'public'
                        where c.relkind = 'r' and not c.relrowsecurity
                          and c.relname not in ('workspace_members', 'audit_events')
                        order by 1""")
                .query(String.class).list();
        assertThat(unprotected).as("tables with workspace_id but no RLS policy (add them in a migration)").isEmpty();
    }

    @Test
    void exportContainsOnlyTheWorkspacesData() throws Exception {
        WorkspaceAccess owner = fixtures.newWorkspace();
        WorkspaceAccess other = fixtures.newWorkspace();
        fixtures.lead(owner, "Export, \"Quoted\" Kft.", "+36305556666");
        fixtures.lead(other, "Not Mine Kft.", "+36307778888");

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        TenantContext.callAs(owner.workspaceId(), () -> {
            export.write(owner, out);
            return null;
        });
        Map<String, String> files = new HashMap<>();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(out.toByteArray()))) {
            for (ZipEntry e; (e = zip.getNextEntry()) != null; ) files.put(e.getName(), new String(zip.readAllBytes(), StandardCharsets.UTF_8));
        }
        assertThat(files).containsKeys("companies.csv", "leads.csv", "calls.csv", "deals.csv", "proposals.csv", "audit_log.csv", "README.txt");
        assertThat(files.get("companies.csv")).contains("\"Export, \"\"Quoted\"\" Kft.\"").doesNotContain("Not Mine");
        assertThat(files.get("phone_numbers.csv")).contains("+36305556666").doesNotContain("+36307778888");
        assertThat(audit.forWorkspace(owner, "workspace.exported", 0, 5).total()).isEqualTo(1);
    }

    @Test
    void csvEscapingDefusesFormulas() {
        assertThat(WorkspaceExport.escape("=HYPERLINK(\"x\")")).isEqualTo("\"'=HYPERLINK(\"\"x\"\")\"");
        assertThat(WorkspaceExport.escape("+36301234567")).isEqualTo("+36301234567");
        assertThat(WorkspaceExport.escape("-12.5")).isEqualTo("-12.5");
        assertThat(WorkspaceExport.escape("@SUM(A1)")).isEqualTo("'@SUM(A1)");
    }
}
