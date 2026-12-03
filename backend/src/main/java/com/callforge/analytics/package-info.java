/**
 * Analytics: read-only reporting over calls, leads and queues using jOOQ and PostgreSQL
 * aggregations. Owns no tables; KPI denominators are defined in docs/architecture/analytics.md.
 */
@org.springframework.modulith.ApplicationModule(displayName = "Analytics")
package com.callforge.analytics;
