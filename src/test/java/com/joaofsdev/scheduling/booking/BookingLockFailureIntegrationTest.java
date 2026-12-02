package com.joaofsdev.scheduling.booking;

import static com.joaofsdev.scheduling.support.ParallelRequests.postJson;
import static org.assertj.core.api.Assertions.assertThat;

import com.joaofsdev.scheduling.shared.persistence.AdvisoryLockNamespaces;
import com.joaofsdev.scheduling.support.IntegrationTest;
import com.joaofsdev.scheduling.support.ParallelRequests;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.time.DayOfWeek;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * When the booking transaction cannot get a database lock, the client gets 503 with Retry-After,
 * not a 500 and not a 409 (the slot may well be free). Both causes are produced for real, with a
 * second connection playing the other transaction.
 */
class BookingLockFailureIntegrationTest extends IntegrationTest {

    private static final String TUESDAY_10_00 = "2030-01-08T13:00:00Z";
    private static final String PROVIDER_LOCK =
            "SELECT pg_advisory_xact_lock(" + AdvisoryLockNamespaces.BOOKING_INSERT + ", hashtext(?::text))";

    @Autowired
    private DataSource dataSource;

    private final ParallelRequests http = new ParallelRequests();

    private UUID providerId;
    private UUID offeringId;
    private UUID customerId;

    @BeforeEach
    void setUp() {
        providerId = given.provider("ana-personal");
        given.availability(providerId, DayOfWeek.TUESDAY, "09:00", "18:00");
        offeringId = given.offering(providerId, 60);
        customerId = given.customer("bob@example.com");
    }

    /** 55P03: another transaction holds the provider's booking lock for longer than lock_timeout (2 s). */
    @Test
    void shouldReturn503WithRetryAfterWhenTheProviderLockIsNotFreedWithin2Seconds() throws Exception {
        HttpResponse<String> response;
        long elapsedMillis;
        try (Connection other = dataSource.getConnection()) {
            other.setAutoCommit(false);
            execute(other, PROVIDER_LOCK, providerId);

            long start = System.nanoTime();
            response = http.send(book());
            elapsedMillis = Duration.ofNanos(System.nanoTime() - start).toMillis();
            other.rollback();
        }

        assertTemporarilyUnavailable(response);
        assertThat(elapsedMillis).isBetween(2_000L, 6_000L);
        assertThat(bookingRows()).isZero();
        // The lock is gone: the very same request now succeeds, as the 503 promised.
        assertThat(http.send(book()).statusCode()).isEqualTo(201);
    }

    /**
     * 40P01: a real deadlock. The other transaction locks the customer row; the booking transaction
     * takes the provider's advisory lock and its INSERT waits for that row (foreign-key check); then
     * the other transaction asks for the advisory lock. Each waits for the other. The booking
     * started waiting first, so its deadlock check runs first (after deadlock_timeout, 1 s, before
     * the 2 s lock_timeout) and it is the transaction PostgreSQL aborts.
     */
    @Test
    void shouldReturn503WhenTheBookingTransactionIsTheDeadlockVictim() throws Exception {
        HttpResponse<String> response;
        try (Connection other = dataSource.getConnection()) {
            other.setAutoCommit(false);
            execute(other, "SELECT id FROM customer WHERE id = ? FOR UPDATE", customerId);

            CompletableFuture<HttpResponse<String>> booking = CompletableFuture.supplyAsync(() -> send(book()));
            waitUntilTheBookingInsertIsWaitingForALock();

            execute(other, PROVIDER_LOCK, providerId); // closes the cycle; returns once the booking is aborted
            other.rollback();
            response = booking.get(10, TimeUnit.SECONDS);
        }

        assertTemporarilyUnavailable(response);
        assertThat(bookingRows()).isZero();
    }

    private void assertTemporarilyUnavailable(HttpResponse<String> response) throws Exception {
        assertThat(response.statusCode()).isEqualTo(503);
        assertThat(response.headers().firstValue("Retry-After")).hasValue("1");
        assertThat(response.headers().firstValue("Content-Type")).hasValueSatisfying(
                type -> assertThat(type).startsWith("application/problem+json"));
        assertThat(objectMapper.readTree(response.body()).get("type").asText())
                .isEqualTo("urn:slotguard:problem:temporarily-unavailable");
    }

    private void waitUntilTheBookingInsertIsWaitingForALock() throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (System.nanoTime() < deadline) {
            Integer waiting = jdbc.queryForObject("""
                    SELECT count(*) FROM pg_stat_activity
                    WHERE wait_event_type = 'Lock' AND query ILIKE 'insert into booking%'
                    """, Integer.class);
            if (waiting != null && waiting > 0) {
                return;
            }
            Thread.sleep(20);
        }
        throw new AssertionError("The booking INSERT never started waiting for the customer row");
    }

    private HttpRequest book() {
        return postJson(baseUrl() + "/api/v1/bookings", accessToken(customerId, "CUSTOMER"), """
                {"offeringId": "%s", "startAt": "%s"}
                """.formatted(offeringId, TUESDAY_10_00));
    }

    private HttpResponse<String> send(HttpRequest request) {
        try {
            return http.send(request);
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
    }

    private int bookingRows() {
        return jdbc.queryForObject("SELECT count(*) FROM booking", Integer.class);
    }

    private static void execute(Connection connection, String sql, UUID id) throws Exception {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setObject(1, id);
            statement.execute();
        }
    }
}
