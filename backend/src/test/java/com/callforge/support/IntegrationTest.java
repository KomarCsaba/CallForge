package com.callforge.support;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Base class for integration tests against a real PostgreSQL. Uses Testcontainers by default;
 * set CALLFORGE_TEST_DB_URL (plus _USER/_PASSWORD) to run against an existing database instead.
 * Tests create their own users and workspaces, so they never depend on each other's data.
 */
@SpringBootTest
public abstract class IntegrationTest {

    private static final PostgreSQLContainer POSTGRES;

    static {
        if (System.getenv("CALLFORGE_TEST_DB_URL") == null) {
            POSTGRES = new PostgreSQLContainer("postgres:17-alpine");
            POSTGRES.start();
        } else {
            POSTGRES = null;
        }
    }

    public static final String OPERATOR_EMAIL = "operator@callforge.test";

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        // Many sign-ups from one "IP" during a test run; the limiter itself has a unit test.
        registry.add("callforge.security.rate-limit.auth-per-minute", () -> 100_000);
        registry.add("callforge.platform.operator-emails", () -> OPERATOR_EMAIL);
        registry.add("callforge.platform.require-2fa", () -> false);
        registry.add("callforge.email.dev-outbox", () -> true);
        registry.add("callforge.email.sync-interval", () -> "1h");
        registry.add("callforge.discovery.demo", () -> true);
        registry.add("callforge.discovery.allow-private-addresses", () -> true);
        registry.add("callforge.discovery.check-interval", () -> "1h");
        registry.add("callforge.ai.dev", () -> true);
        if (POSTGRES != null) {
            registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
            registry.add("spring.datasource.username", POSTGRES::getUsername);
            registry.add("spring.datasource.password", POSTGRES::getPassword);
        } else {
            registry.add("spring.datasource.url", () -> System.getenv("CALLFORGE_TEST_DB_URL"));
            registry.add("spring.datasource.username", () -> System.getenv().getOrDefault("CALLFORGE_TEST_DB_USER", "callforge"));
            registry.add("spring.datasource.password", () -> System.getenv().getOrDefault("CALLFORGE_TEST_DB_PASSWORD", "callforge"));
        }
    }
}
