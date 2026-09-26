package com.example.aimatch.config;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.LinkedHashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

@EnabledIfSystemProperty(named = "dm.integration", matches = "true")
class DmV2SchemaIntegrationTest {
    private static final Set<String> EXPECTED_TABLES = Set.of(
            "RESUME_EVIDENCE",
            "JOB_REQUIREMENT",
            "JOB_WEIGHT_SNAPSHOT",
            "MATCH_RUN",
            "REQUIREMENT_EVIDENCE_LINK",
            "MATCH_REQUIREMENT_RESULT",
            "GRAPH_SYNC_TASK");
    private static final Set<String> EXPECTED_APPLICATION_COLUMNS = Set.of(
            "MATCH_RUN_ID", "ENGINE_VERSION", "WEIGHT_VERSION", "ELIGIBILITY_STATUS");
    private static final Set<String> EXPECTED_GRAPH_TASK_COLUMNS = Set.of("SOURCE_KEY");
    private static final Set<String> EXPECTED_JOB_WEIGHT_COLUMNS = Set.of(
            "FORMULA_PROFILE", "CANDIDATE_AUDIENCE", "AUDIENCE_IMPORTANCE", "MIN_FORMAL_WORK_MONTHS",
            "MAX_FORMAL_WORK_MONTHS", "GRADUATION_YEAR_FROM", "GRADUATION_YEAR_TO");
    private static final Set<String> EXPECTED_MATCH_RUN_COLUMNS = Set.of(
            "ALGORITHM_SNAPSHOT_JSON", "RECOMMENDATION_TIER", "CORE_GAP_COUNT", "AUDIENCE_STATUS");
    private static final Set<String> EXPECTED_TRACE_INDEXES = Set.of(
            "IDX_MATCH_RUN_ENGINE_CREATED", "IDX_APPLICATIONS_MATCH_RUN", "IDX_GRAPH_SYNC_SOURCE_KEY_STATUS");

    @Test
    void createsAndVerifiesV2TablesOnConfiguredDmDatabase() throws Exception {
        DriverManagerDataSource dataSource = new DriverManagerDataSource();
        dataSource.setDriverClassName("dm.jdbc.driver.DmDriver");
        dataSource.setUrl(requiredProperty("dm.url"));
        dataSource.setUsername(requiredProperty("dm.username"));
        dataSource.setPassword(requiredProperty("dm.password"));

        new DatabaseCompatibilityMigrator(dataSource).run(null);

        Set<String> actual = new LinkedHashSet<>();
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("SELECT TABLE_NAME FROM USER_TABLES")) {
            while (result.next()) {
                String tableName = result.getString(1);
                if (tableName != null && EXPECTED_TABLES.contains(tableName.toUpperCase())) actual.add(tableName.toUpperCase());
            }
        }
        assertEquals(EXPECTED_TABLES, actual);

        Set<String> applicationColumns = new LinkedHashSet<>();
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("SELECT COLUMN_NAME FROM USER_TAB_COLUMNS WHERE TABLE_NAME = 'APPLICATIONS'")) {
            while (result.next()) {
                String columnName = result.getString(1);
                if (columnName != null && EXPECTED_APPLICATION_COLUMNS.contains(columnName.toUpperCase())) {
                    applicationColumns.add(columnName.toUpperCase());
                }
            }
        }
        assertEquals(EXPECTED_APPLICATION_COLUMNS, applicationColumns);

        Set<String> graphTaskColumns = new LinkedHashSet<>();
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("SELECT COLUMN_NAME FROM USER_TAB_COLUMNS WHERE TABLE_NAME = 'GRAPH_SYNC_TASK'")) {
            while (result.next()) {
                String columnName = result.getString(1);
                if (columnName != null && EXPECTED_GRAPH_TASK_COLUMNS.contains(columnName.toUpperCase())) {
                    graphTaskColumns.add(columnName.toUpperCase());
                }
            }
        }
        assertEquals(EXPECTED_GRAPH_TASK_COLUMNS, graphTaskColumns);

        assertEquals(EXPECTED_JOB_WEIGHT_COLUMNS, columns(connectionColumns(dataSource, "JOB_WEIGHT_SNAPSHOT"),
                EXPECTED_JOB_WEIGHT_COLUMNS));
        assertEquals(EXPECTED_MATCH_RUN_COLUMNS, columns(connectionColumns(dataSource, "MATCH_RUN"),
                EXPECTED_MATCH_RUN_COLUMNS));

        Set<String> traceIndexes = new LinkedHashSet<>();
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("SELECT INDEX_NAME FROM USER_INDEXES")) {
            while (result.next()) {
                String indexName = result.getString(1);
                if (indexName != null && EXPECTED_TRACE_INDEXES.contains(indexName.toUpperCase())) {
                    traceIndexes.add(indexName.toUpperCase());
                }
            }
        }
        assertEquals(EXPECTED_TRACE_INDEXES, traceIndexes);
    }

    private static Set<String> connectionColumns(DriverManagerDataSource dataSource, String tableName) throws Exception {
        Set<String> result = new LinkedHashSet<>();
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery("SELECT COLUMN_NAME FROM USER_TAB_COLUMNS WHERE TABLE_NAME = '" + tableName + "'")) {
            while (rows.next()) result.add(rows.getString(1).toUpperCase());
        }
        return result;
    }

    private static Set<String> columns(Set<String> actual, Set<String> expected) {
        Set<String> result = new LinkedHashSet<>(actual);
        result.retainAll(expected);
        return result;
    }

    private static String requiredProperty(String key) {
        String value = System.getProperty(key);
        if (value == null || value.isBlank()) throw new IllegalStateException("Missing required system property: " + key);
        return value;
    }
}
