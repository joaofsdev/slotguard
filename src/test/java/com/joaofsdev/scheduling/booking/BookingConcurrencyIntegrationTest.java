package com.joaofsdev.scheduling.booking;

import static com.joaofsdev.scheduling.support.ParallelRequests.countByStatus;
import static com.joaofsdev.scheduling.support.ParallelRequests.postJson;
import static org.assertj.core.api.Assertions.assertThat;

import com.joaofsdev.scheduling.support.IntegrationTest;
import com.joaofsdev.scheduling.support.ParallelRequests;
import java.net.URI;
import java.net.http.HttpRequest;
import java.time.DayOfWeek;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;

/**
 * The proof that double booking is impossible: many real HTTP requests for the same time, released
 * at the same instant, against a real PostgreSQL. Each request runs on its own server thread and
 * its own transaction, exactly as in production.
 *
 * <p>Every request passes every Java-side check (the slot is free when each one looks), so if the
 * guarantee depended on Java code more than one would succeed. Only the database's exclusion
 * constraint can let exactly one through. DoubleBookingExperimentTest shows what happens without it.
 */
class BookingConcurrencyIntegrationTest extends IntegrationTest {

    private static final int REQUESTS = 50;
    private static final String TUESDAY_10_00 = "2030-01-08T13:00:00Z"; // 10:00 in America/Sao_Paulo
    private static final String TUESDAY_10_30 = "2030-01-08T13:30:00Z";

    private final ParallelRequests http = new ParallelRequests();

    private UUID providerId;
    private UUID offeringId;
    private List<String> customerTokens;

    @BeforeEach
    void setUp() {
        providerId = given.provider("ana-personal");
        given.availability(providerId, DayOfWeek.TUESDAY, "09:00", "18:00");
        offeringId = given.offering(providerId, 60);
        // 50 different customers, like 50 people clicking "book" at the same moment.
        customerTokens = new ArrayList<>();
        for (int i = 0; i < REQUESTS; i++) {
            customerTokens.add(accessToken(given.customer("customer" + i + "@example.com"), "CUSTOMER"));
        }
    }

    /**
     * Repeated because the failure it guards against is a race: before the advisory lock, 7 of 20
     * repetitions ended with 49 HTTP 500 (deadlocks, then pool timeouts) instead of 49 409.
     */
    @RepeatedTest(5)
    void shouldConfirmExactlyOneOf50ParallelRequestsForTheSameSlot() throws Exception {
        List<Integer> statuses = http.fireTogether(REQUESTS, i -> bookingRequest(customerTokens.get(i), TUESDAY_10_00));

        Map<Integer, Long> countByStatus = countByStatus(statuses);
        assertThat(countByStatus).containsOnlyKeys(201, 409);
        assertThat(countByStatus.get(201)).isEqualTo(1);
        assertThat(countByStatus.get(409)).isEqualTo(49);
        assertThat(confirmedBookings()).isEqualTo(1);
    }

    /**
     * Different but overlapping times (10:00-11:00 and 10:30-11:30), half the requests each: still
     * only one can win, because the constraint compares ranges, not start times.
     */
    @Test
    void shouldConfirmOnlyOneWhenParallelRequestsAskForOverlappingTimes() throws Exception {
        List<Integer> statuses = http.fireTogether(REQUESTS, i -> bookingRequest(customerTokens.get(i),
                i % 2 == 0 ? TUESDAY_10_00 : TUESDAY_10_30));

        Map<Integer, Long> countByStatus = countByStatus(statuses);
        assertThat(countByStatus.get(201)).isEqualTo(1);
        assertThat(countByStatus.get(409)).isEqualTo(REQUESTS - 1);
        assertThat(confirmedBookings()).isEqualTo(1);
    }

    /** Optimistic locking: of two simultaneous cancels, one wins and the other gets a 409. */
    @Test
    void shouldLetOnlyOneOfTwoParallelCancelsSucceed() throws Exception {
        String created = http.send(bookingRequest(customerTokens.getFirst(), TUESDAY_10_00)).body();
        String bookingId = objectMapper.readTree(created).get("id").asText();
        List<String> cancellers = List.of(customerTokens.getFirst(), accessToken(providerId, "PROVIDER"));

        List<Integer> statuses = http.fireTogether(2, i -> HttpRequest.newBuilder(URI.create(
                        baseUrl() + "/api/v1/bookings/" + bookingId + "/cancel"))
                .header("Authorization", "Bearer " + cancellers.get(i))
                .POST(HttpRequest.BodyPublishers.noBody())
                .build());

        assertThat(statuses).containsExactlyInAnyOrder(200, 409);
    }

    private HttpRequest bookingRequest(String token, String startAt) {
        return postJson(baseUrl() + "/api/v1/bookings", token, """
                {"offeringId": "%s", "startAt": "%s"}
                """.formatted(offeringId, startAt));
    }

    private int confirmedBookings() {
        return jdbc.queryForObject("SELECT count(*) FROM booking WHERE status = 'CONFIRMED'", Integer.class);
    }
}
