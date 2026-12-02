package com.joaofsdev.scheduling.support;

import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Empties every application table before each integration test, so tests never depend on each
 * other's data. The table list is read from the database, so new migrations need no change here.
 *
 * <p>Truncating is used instead of rolling back a test transaction because the HTTP requests in
 * the tests (and later the concurrency tests) commit in their own threads and transactions.
 */
public final class DatabaseCleaner {

    private DatabaseCleaner() {
    }

    public static void clean(JdbcTemplate jdbc) {
        List<String> tables = jdbc.queryForList("""
                SELECT tablename FROM pg_tables
                WHERE schemaname = 'public' AND tablename <> 'flyway_schema_history'
                """, String.class);
        if (!tables.isEmpty()) {
            jdbc.execute("TRUNCATE TABLE " + String.join(", ", tables) + " CASCADE");
        }
    }
}
