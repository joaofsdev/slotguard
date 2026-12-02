package com.joaofsdev.scheduling.support;

import java.sql.Timestamp;
import java.time.Clock;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

/** Inserts rows directly with SQL, to arrange test scenarios without going through the API. */
public class TestData {

    public static final String PROVIDER_TIME_ZONE = "America/Sao_Paulo";

    private final JdbcTemplate jdbc;
    private final Clock clock;

    public TestData(JdbcTemplate jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /** A provider account and profile, in America/Sao_Paulo. Returns the provider (and user) id. */
    public UUID provider(String slug) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO user_account (id, email, password_hash, role, created_at)
                VALUES (?, ?, 'not-a-real-hash', 'PROVIDER', ?)
                """, id, slug + "@example.com", Timestamp.from(clock.instant()));
        jdbc.update("INSERT INTO provider (id, name, time_zone, slug) VALUES (?, ?, ?, ?)",
                id, "Provider " + slug, PROVIDER_TIME_ZONE, slug);
        return id;
    }
}
