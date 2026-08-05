package com.urlshortener.migration;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * INFRASTRUCTURE-DEPENDENT INTEGRATION TEST — requires a working Docker
 * installation on the host (Testcontainers starts a real PostgreSQL
 * container to actually run this migration). This class is intentionally
 * named with the "IT" suffix so Maven Surefire's default include patterns
 * (*Test, *Tests, *TestCase) skip it automatically, and no Failsafe plugin
 * is configured — so it is NEVER executed by `mvn clean verify` on this
 * development machine, where Docker is unavailable (see
 * docs/architecture-decisions.md ADR-014).
 *
 * <p>To run this test explicitly on a Docker-enabled machine:
 * {@code mvn test -Dtest=FlywayMigrationIT}
 */
@Testcontainers
class FlywayMigrationIT {

    @Container
    private final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16.4-alpine")
            .withDatabaseName("urlshortener")
            .withUsername("urlshortener")
            .withPassword("test_only");

    @Test
    void migrationCreatesShortUrlsTableWithApprovedSchema() throws Exception {
        Flyway flyway = Flyway.configure()
                .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                .load();

        flyway.migrate();

        try (Connection connection = DriverManager.getConnection(
                postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())) {
            DatabaseMetaData metaData = connection.getMetaData();

            try (ResultSet columns = metaData.getColumns(null, null, "short_urls", null)) {
                List<String> columnNames = new ArrayList<>();
                while (columns.next()) {
                    columnNames.add(columns.getString("COLUMN_NAME"));
                }

                assertThat(columnNames).containsExactlyInAnyOrder(
                        "id", "short_code", "long_url", "active",
                        "custom_alias_used", "created_at", "expires_at", "deactivated_at");
            }
        }
    }
}
