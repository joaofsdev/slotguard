package com.joaofsdev.scheduling.booking;

import static org.assertj.core.api.Assertions.assertThat;

import com.joaofsdev.scheduling.support.IntegrationTest;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.DayOfWeek;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * The proof that double booking is impossible: many real HTTP requests for the same time, released
 * at the same instant, against a real PostgreSQL. Each request runs on its own server thread and
 * its own transaction, exactly as in production.
 *
 * <p>Every request passes every Java-side check (the slot is free when each one looks), so if the
 * guarantee depended on Java code more than one would succeed. Only the database's exclusion
 * constraint can let exactly one through.
 */
class BookingConcurrencyIntegrationTest extends IntegrationTest {

    private static final int REQUESTS = 50;
    private static final String TUESDAY_10_00 = "2030-01-08T13:00:00Z"; // 10:00 in America/Sao_Paulo
    private static final String TUESDAY_10_30 = "2030-01-08T13:30:00Z";

    private final HttpClient http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();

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

    @Test
    void shouldConfirmExactlyOneOf50ParallelRequestsForTheSameSlot() throws Exception {
        List<Integer> statuses = fireTogether(i -> bookingRequest(customerTokens.get(i), TUESDAY_10_00));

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
        List<Integer> statuses = fireTogether(i -> bookingRequest(customerTokens.get(i),
                i % 2 == 0 ? TUESDAY_10_00 : TUESDAY_10_30));

        Map<Integer, Long> countByStatus = countByStatus(statuses);
        assertThat(countByStatus.get(201)).isEqualTo(1);
        assertThat(countByStatus.get(409)).isEqualTo(REQUESTS - 1);
        assertThat(confirmedBookings()).isEqualTo(1);
    }

    /** Optimistic locking: of two simultaneous cancels, one wins and the other gets a 409. */
    @Test
    void shouldLetOnlyOneOfTwoParallelCancelsSucceed() throws Exception {
        HttpResponse<String> created = http.send(bookingRequest(customerTokens.getFirst(), TUESDAY_10_00),
                HttpResponse.BodyHandlers.ofString());
        String bookingId = objectMapper.readTree(created.body()).get("id").asText();
        String providerToken = accessToken(providerId, "PROVIDER");
        List<String> cancellers = List.of(customerTokens.getFirst(), providerToken);

        List<Integer> statuses = fire(2, i -> HttpRequest.newBuilder(URI.create(
                        baseUrl() + "/api/v1/bookings/" + bookingId + "/cancel"))
                .header("Authorization", "Bearer " + cancellers.get(i))
                .POST(HttpRequest.BodyPublishers.noBody())
                .build());

        assertThat(statuses).containsExactlyInAnyOrder(200, 409);
    }

    private List<Integer> fireTogether(Function<Integer, HttpRequest> requestFor) throws Exception {
        return fire(REQUESTS, requestFor);
    }

    /**
     * Prepares every request, parks each thread on the latch, then releases all of them at once,
     * so they hit the server together instead of trickling in one by one.
     */
    private List<Integer> fire(int count, Function<Integer, HttpRequest> requestFor) throws Exception {
        CountDownLatch startSignal = new CountDownLatch(1);
        List<Future<Integer>> futures = new ArrayList<>();
        try (ExecutorService executor = Executors.newFixedThreadPool(count)) {
            for (int i = 0; i < count; i++) {
                HttpRequest request = requestFor.apply(i);
                futures.add(executor.submit(() -> {
                    startSignal.await();
                    return http.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
                }));
            }
            startSignal.countDown();
        }
        List<Integer> statuses = new ArrayList<>();
        for (Future<Integer> future : futures) {
            statuses.add(future.get());
        }
        return statuses;
    }

    private HttpRequest bookingRequest(String token, String startAt) {
        String body = """
                {"offeringId": "%s", "startAt": "%s"}
                """.formatted(offeringId, startAt);
        return HttpRequest.newBuilder(URI.create(baseUrl() + "/api/v1/bookings"))
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
    }

    private static Map<Integer, Long> countByStatus(List<Integer> statuses) {
        return statuses.stream().collect(Collectors.groupingBy(Function.identity(), Collectors.counting()));
    }

    private int confirmedBookings() {
        return jdbc.queryForObject("SELECT count(*) FROM booking WHERE status = 'CONFIRMED'", Integer.class);
    }
}
