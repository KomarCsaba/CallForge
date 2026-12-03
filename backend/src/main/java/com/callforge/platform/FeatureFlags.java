package com.callforge.platform;

import com.callforge.shared.AuditEvent;
import com.callforge.shared.ForbiddenException;
import org.jspecify.annotations.Nullable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Public API: is a feature available to a workspace? A workspace override wins over the platform default. */
@Service
public class FeatureFlags {

    private final JdbcClient jdbc;
    private final ApplicationEventPublisher events;

    private final org.springframework.beans.factory.ObjectProvider<com.callforge.shared.PlanLimits> limits;

    FeatureFlags(JdbcClient jdbc, ApplicationEventPublisher events,
                 org.springframework.beans.factory.ObjectProvider<com.callforge.shared.PlanLimits> limits) {
        this.limits = limits;
        this.jdbc = jdbc;
        this.events = events;
    }

    public record FlagView(Feature key, boolean enabled, @Nullable Instant updatedAt) {
    }

    /** What the workspace may use: the operators' switches, narrowed by the workspace's subscription plan. */
    public Map<Feature, Boolean> forWorkspace(UUID workspaceId) {
        Map<Feature, Boolean> result = switchedOn(workspaceId);
        com.callforge.shared.PlanLimits plan = limits.getIfAvailable();
        if (plan != null) {
            for (String locked : plan.lockedFeatures(workspaceId)) known(locked, f -> result.put(f, false));
        }
        return result;
    }

    /** The operators' switches alone (platform default, then workspace override), ignoring the plan. */
    public boolean isSwitchedOn(UUID workspaceId, Feature feature) {
        return switchedOn(workspaceId).get(feature);
    }

    private Map<Feature, Boolean> switchedOn(UUID workspaceId) {
        Map<Feature, Boolean> result = new EnumMap<>(Feature.class);
        for (Feature f : Feature.values()) result.put(f, true);
        rows("select key, enabled, updated_at from feature_flags").forEach(r -> known(r.key(), f -> result.put(f, r.enabled())));
        overrides(workspaceId).forEach(result::put);
        return result;
    }

    public boolean isEnabled(UUID workspaceId, Feature feature) {
        return forWorkspace(workspaceId).get(feature);
    }

    public void require(UUID workspaceId, Feature feature) {
        if (!isEnabled(workspaceId, feature)) {
            if (isSwitchedOn(workspaceId, feature)) {
                throw new ForbiddenException("plan-upgrade-required", "This feature is not included in your plan.");
            }
            throw new ForbiddenException("feature-disabled", "This feature is not available in this workspace.");
        }
    }

    // ------------------------------------------------------------------ administration

    List<FlagView> global() {
        Map<Feature, FlagView> byKey = new EnumMap<>(Feature.class);
        for (Feature f : Feature.values()) byKey.put(f, new FlagView(f, true, null));
        rows("select key, enabled, updated_at from feature_flags")
                .forEach(r -> known(r.key(), f -> byKey.put(f, new FlagView(f, r.enabled(), r.updatedAt()))));
        return List.copyOf(byKey.values());
    }

    Map<Feature, Boolean> overrides(UUID workspaceId) {
        Map<Feature, Boolean> result = new HashMap<>();
        jdbc.sql("select key, enabled, updated_at from workspace_features where workspace_id = ?").param(workspaceId)
                .query(FeatureFlags::row).list().forEach(r -> known(r.key(), f -> result.put(f, r.enabled())));
        return result;
    }

    @Transactional
    void setGlobal(Feature feature, boolean enabled, UUID operatorId) {
        jdbc.sql("""
                        insert into feature_flags (key, enabled, updated_at, updated_by) values (?, ?, now(), ?)
                        on conflict (key) do update set enabled = excluded.enabled, updated_at = now(), updated_by = excluded.updated_by""")
                .param(feature.name()).param(enabled).param(operatorId).update();
        events.publishEvent(new AuditEvent(null, operatorId, "platform.feature_default_changed", null, null,
                Map.of("feature", feature.name(), "enabled", enabled)));
    }

    /** {@code enabled} null removes the override, so the platform default applies again. */
    @Transactional
    void setOverride(UUID workspaceId, Feature feature, @Nullable Boolean enabled, UUID operatorId) {
        if (enabled == null) {
            jdbc.sql("delete from workspace_features where workspace_id = ? and key = ?").param(workspaceId).param(feature.name()).update();
        } else {
            jdbc.sql("""
                            insert into workspace_features (workspace_id, key, enabled, updated_at, updated_by) values (?, ?, ?, now(), ?)
                            on conflict (workspace_id, key) do update set enabled = excluded.enabled, updated_at = now(),
                                                                          updated_by = excluded.updated_by""")
                    .param(workspaceId).param(feature.name()).param(enabled).param(operatorId).update();
        }
        Map<String, Object> detail = new HashMap<>();
        detail.put("feature", feature.name());
        detail.put("enabled", enabled == null ? "default" : enabled);
        events.publishEvent(AuditEvent.workspace(workspaceId, operatorId, "platform.feature_changed", "workspace", workspaceId, detail));
    }

    private record Row(String key, boolean enabled, @Nullable Instant updatedAt) {
    }

    private List<Row> rows(String sql) {
        return jdbc.sql(sql).query(FeatureFlags::row).list();
    }

    private static Row row(java.sql.ResultSet rs, int n) throws java.sql.SQLException {
        Timestamp ts = rs.getTimestamp(3);
        return new Row(rs.getString(1), rs.getBoolean(2), ts == null ? null : ts.toInstant());
    }

    private static void known(String key, java.util.function.Consumer<Feature> then) {
        try {
            then.accept(Feature.valueOf(key));
        } catch (IllegalArgumentException ignored) {
            // a flag from a newer release; not known to this one
        }
    }
}
