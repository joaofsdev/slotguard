package com.joaofsdev.scheduling.support;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.DayOfWeek;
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

    /** A provider account and profile, in America/Sao_Paulo (UTC-3). Returns the provider (and user) id. */
    public UUID provider(String slug) {
        return provider(slug, PROVIDER_TIME_ZONE);
    }

    /** A provider account and profile in the given IANA time zone, e.g. "America/New_York". */
    public UUID provider(String slug, String timeZone) {
        UUID id = account(slug + "@example.com", "PROVIDER");
        jdbc.update("INSERT INTO provider (id, name, time_zone, slug) VALUES (?, ?, ?, ?)",
                id, "Provider " + slug, timeZone, slug);
        return id;
    }

    /** A customer account and profile. Returns the customer (and user) id. */
    public UUID customer(String email) {
        UUID id = account(email, "CUSTOMER");
        jdbc.update("INSERT INTO customer (id, name) VALUES (?, ?)", id, "Customer " + email);
        return id;
    }

    /** An active offering of the given duration. Returns its id. */
    public UUID offering(UUID providerId, int durationMinutes) {
        return offering(providerId, "Session", durationMinutes);
    }

    /** An active offering with the given name and duration, price 100.00. Returns its id. */
    public UUID offering(UUID providerId, String name, int durationMinutes) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO offering (id, provider_id, name, duration_minutes, price, created_at)
                VALUES (?, ?, ?, ?, 100.00, ?)
                """, id, providerId, name, durationMinutes, Timestamp.from(clock.instant()));
        return id;
    }

    /** One weekly window, e.g. availability(id, TUESDAY, "09:00", "18:00"), in the provider's zone. */
    public void availability(UUID providerId, DayOfWeek day, String start, String end) {
        jdbc.update("""
                INSERT INTO weekly_availability (id, provider_id, day_of_week, start_time, end_time)
                VALUES (?, ?, ?, ?::time, ?::time)
                """, UUID.randomUUID(), providerId, day.getValue(), start, end);
    }

    private UUID account(String email, String role) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO user_account (id, email, password_hash, role, created_at)
                VALUES (?, ?, 'not-a-real-hash', ?, ?)
                """, id, email, role, Timestamp.from(clock.instant()));
        return id;
    }
}
