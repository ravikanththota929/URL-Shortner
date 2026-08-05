package com.urlshortener.migration;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Infrastructure-independent, statically-reviewable checks of the Flyway
 * migration SQL. This test does NOT connect to any database — it only reads
 * the migration file from the classpath and asserts on its contents, so it
 * runs safely as part of {@code mvn clean verify} with no PostgreSQL
 * available (see docs/architecture-decisions.md ADR-014).
 */
class FlywayMigrationFilesTest {

    private static final String V1_MIGRATION_PATH = "db/migration/V1__create_short_urls_table.sql";
    private static final String V2_MIGRATION_PATH = "db/migration/V2__create_click_events_table.sql";

    @Test
    void baselineMigrationFileExists() {
        assertThat(readMigrationFile(V1_MIGRATION_PATH)).isNotBlank();
    }

    @Test
    void baselineMigrationDefinesShortUrlsTableWithApprovedColumns() {
        String sql = readMigrationFile(V1_MIGRATION_PATH).toLowerCase();

        assertThat(sql).contains("create table short_urls");
        assertThat(sql).contains("short_code");
        assertThat(sql).contains("long_url");
        assertThat(sql).contains("active");
        assertThat(sql).contains("custom_alias_used");
        assertThat(sql).contains("created_at");
        assertThat(sql).contains("expires_at");
        assertThat(sql).contains("deactivated_at");
        assertThat(sql).contains("unique");
    }

    @Test
    void baselineMigrationDoesNotIncludeDroppedVersionColumn() {
        String sql = readMigrationFile(V1_MIGRATION_PATH).toLowerCase();

        // Architecture review (AI-002) / ADR: optimistic-locking `version`
        // column was explicitly dropped as unnecessary for this data model.
        assertThat(sql).doesNotContain("version");
    }

    @Test
    void clickEventsMigrationFileExists() {
        assertThat(readMigrationFile(V2_MIGRATION_PATH)).isNotBlank();
    }

    @Test
    void clickEventsMigrationDefinesTableWithApprovedColumns() {
        String sql = readMigrationFile(V2_MIGRATION_PATH).toLowerCase();

        assertThat(sql).contains("create table click_events");
        assertThat(sql).contains("short_url_id");
        assertThat(sql).contains("occurred_at");
        assertThat(sql).contains("referrer");
        assertThat(sql).contains("user_agent_family");
        assertThat(sql).contains("visitor_hash");
        assertThat(sql).contains("foreign key");
        assertThat(sql).contains("references short_urls");
    }

    @Test
    void clickEventsMigrationDefinesSupportingIndex() {
        String sql = readMigrationFile(V2_MIGRATION_PATH).toLowerCase();

        assertThat(sql).contains("create index");
        assertThat(sql).contains("short_url_id, occurred_at");
    }

    private String readMigrationFile(String path) {
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(path)) {
            Objects.requireNonNull(in, "Migration file not found on classpath: " + path);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
