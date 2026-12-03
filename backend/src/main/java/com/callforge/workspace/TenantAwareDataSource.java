package com.callforge.workspace;

import com.callforge.shared.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.datasource.DelegatingDataSource;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.UUID;

/**
 * Puts every borrowed connection into the right row-level security context: inside a workspace
 * request it switches to the {@code callforge_tenant} role with {@code app.workspace_id} set
 * (V7__security.sql defines the policies); otherwise it resets both. Both settings are applied
 * on each checkout in one round trip, so nothing leaks between pooled uses of a connection.
 */
class TenantAwareDataSource extends DelegatingDataSource {

    private static final Logger log = LoggerFactory.getLogger(TenantAwareDataSource.class);
    static final String TENANT_ROLE = "callforge_tenant";

    private volatile Boolean enabled;

    TenantAwareDataSource(DataSource target) {
        super(target);
    }

    @Override
    public Connection getConnection() throws SQLException {
        return prepare(super.getConnection());
    }

    @Override
    public Connection getConnection(String username, String password) throws SQLException {
        return prepare(super.getConnection(username, password));
    }

    private Connection prepare(Connection connection) throws SQLException {
        UUID workspace = TenantContext.current();
        if (workspace == null && enabled == null) return connection; // before the first tenant request
        if (!isEnabled(connection)) return connection;
        try (PreparedStatement st = connection.prepareStatement(
                "select set_config('role', ?, false), set_config('app.workspace_id', ?, false)")) {
            st.setString(1, workspace == null ? "none" : TENANT_ROLE);
            st.setString(2, workspace == null ? "" : workspace.toString());
            st.execute();
        } catch (SQLException e) {
            connection.close();
            throw e;
        }
        return connection;
    }

    private boolean isEnabled(Connection connection) throws SQLException {
        Boolean value = enabled;
        if (value != null) return value;
        try (PreparedStatement st = connection.prepareStatement(
                "select exists (select 1 from pg_roles where rolname = ?) and pg_has_role(current_user, ?, 'MEMBER')")) {
            st.setString(1, TENANT_ROLE);
            st.setString(2, TENANT_ROLE);
            try (ResultSet rs = st.executeQuery()) {
                value = rs.next() && rs.getBoolean(1);
            }
        } catch (SQLException e) {
            value = false;
        }
        if (!value) log.warn("Row-level security is inactive: role {} is missing or not granted to the database user", TENANT_ROLE);
        enabled = value;
        return value;
    }
}
