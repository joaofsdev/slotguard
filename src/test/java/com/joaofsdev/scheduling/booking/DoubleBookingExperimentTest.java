package com.joaofsdev.scheduling.booking;

import static com.joaofsdev.scheduling.support.ParallelRequests.countByStatus;
import static com.joaofsdev.scheduling.support.ParallelRequests.postJson;
import static org.assertj.core.api.Assertions.assertThat;

import com.joaofsdev.scheduling.booking.application.port.out.BookingRepository;
import com.joaofsdev.scheduling.booking.domain.Booking;
import com.joaofsdev.scheduling.booking.domain.SlotAlreadyTakenException;
import com.joaofsdev.scheduling.booking.domain.TimeSlot;
import com.joaofsdev.scheduling.shared.paging.PageQuery;
import com.joaofsdev.scheduling.shared.paging.PageResult;
import com.joaofsdev.scheduling.support.IntegrationTest;
import com.joaofsdev.scheduling.support.ParallelRequests;
import com.zaxxer.hikari.HikariDataSource;
import java.time.DayOfWeek;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/**
 * The experiment behind the README's "Numbers" section: what the obvious "is it free? then insert"
 * code does under 50 parallel requests, with and without the database's exclusion constraint.
 *
 * <p>The only change to the application is the repository: a test bean wraps the real one and asks
 * "does any confirmed booking overlap?" before every insert, exactly the check from the README.
 * Everything else is the production path: real HTTP, BookingService, one transaction per request.
 *
 * <p>Not part of {@code ./mvnw verify}: the first test asserts that a race happens, which depends
 * on timing, and it drops the constraint. It also runs in its own Spring context (the extra bean),
 * so it gets its own PostgreSQL container and cannot affect the other tests. Run it with:
 * <pre>./mvnw test -Dtest=DoubleBookingExperimentTest -Dslotguard.experiments=true</pre>
 */
@EnabledIfSystemProperty(named = "slotguard.experiments", matches = "true",
        disabledReason = "Experiment, see README 'Numbers': run with -Dslotguard.experiments=true")
class DoubleBookingExperimentTest extends IntegrationTest {

    private static final int REQUESTS = 50;
    private static final String TUESDAY_10_00 = "2030-01-08T13:00:00Z";
    // Same definition as V8__create_booking.sql, to put the constraint back after dropping it.
    private static final String ADD_NO_OVERLAP = """
            ALTER TABLE booking ADD CONSTRAINT booking_no_overlap EXCLUDE USING gist (
                provider_id WITH =,
                tstzrange(start_at, end_at, '[)') WITH &&
            ) WHERE (status = 'CONFIRMED')
            """;

    @TestConfiguration
    static class CheckThenInsertConfiguration {

        @Bean
        @Primary
        BookingRepository checkThenInsertBookingRepository(
                @Qualifier("bookingPersistenceAdapter") BookingRepository real) {
            return new CheckThenInsertBookingRepository(real);
        }
    }

    private final ParallelRequests http = new ParallelRequests();

    @Autowired
    private DataSource dataSource;

    private UUID offeringId;
    private List<String> customerTokens;

    @BeforeEach
    void setUp() {
        UUID providerId = given.provider("ana-personal");
        given.availability(providerId, DayOfWeek.TUESDAY, "09:00", "18:00");
        offeringId = given.offering(providerId, 60);
        customerTokens = new ArrayList<>();
        for (int i = 0; i < REQUESTS; i++) {
            customerTokens.add(accessToken(given.customer("customer" + i + "@example.com"), "CUSTOMER"));
        }
    }

    @AfterEach
    void restoreConstraint() {
        jdbc.execute("DELETE FROM booking"); // the overlapping rows would block re-adding it
        jdbc.execute("ALTER TABLE booking DROP CONSTRAINT IF EXISTS booking_no_overlap");
        jdbc.execute(ADD_NO_OVERLAP);
    }

    @Test
    void withoutTheConstraintCheckThenInsertConfirmsSeveralBookingsForOneSlot() throws Exception {
        jdbc.execute("ALTER TABLE booking DROP CONSTRAINT booking_no_overlap");

        int confirmed = bookTheSameSlot50TimesAndReport("check-then-insert, WITHOUT booking_no_overlap");

        assertThat(confirmed).isGreaterThan(1);
    }

    @Test
    void withTheConstraintExactlyOneIsConfirmedEvenWithTheSameJavaCheck() throws Exception {
        int confirmed = bookTheSameSlot50TimesAndReport("check-then-insert, WITH booking_no_overlap");

        assertThat(confirmed).isEqualTo(1);
    }

    private int bookTheSameSlot50TimesAndReport(String scenario) throws Exception {
        List<Integer> statuses = http.fireTogether(REQUESTS, i -> postJson(baseUrl() + "/api/v1/bookings",
                customerTokens.get(i), """
                        {"offeringId": "%s", "startAt": "%s"}
                        """.formatted(offeringId, TUESDAY_10_00)));
        int confirmed = jdbc.queryForObject("SELECT count(*) FROM booking WHERE status = 'CONFIRMED'", Integer.class);
        int poolSize = dataSource.unwrap(HikariDataSource.class).getMaximumPoolSize();
        System.out.printf("%n[experiment] %s: %d requests -> HTTP %s, CONFIRMED rows = %d (connection pool size %d)%n%n",
                scenario, REQUESTS, countByStatus(statuses), confirmed, poolSize);
        return confirmed;
    }

    /** The race-prone implementation the README warns about, kept only for this experiment. */
    static final class CheckThenInsertBookingRepository implements BookingRepository {

        private final BookingRepository real;

        CheckThenInsertBookingRepository(BookingRepository real) {
            this.real = real;
        }

        @Override
        public void insert(Booking booking) {
            boolean taken = !real.findConfirmedOverlapping(booking.providerId(), booking.startAt(), booking.endAt())
                    .isEmpty();                                           // 1. check
            if (taken) {
                throw new SlotAlreadyTakenException(booking.startAt(), booking.endAt());
            }
            real.insert(booking);                                         // 2. insert
        }

        @Override
        public void update(Booking booking) {
            real.update(booking);
        }

        @Override
        public Optional<Booking> findById(UUID id) {
            return real.findById(id);
        }

        @Override
        public List<TimeSlot> findConfirmedOverlapping(UUID providerId, Instant from, Instant to) {
            return real.findConfirmedOverlapping(providerId, from, to);
        }

        @Override
        public PageResult<Booking> findByProviderStartingBetween(UUID providerId, Instant from, Instant to,
                                                                 PageQuery page) {
            return real.findByProviderStartingBetween(providerId, from, to, page);
        }

        @Override
        public PageResult<Booking> findByCustomer(UUID customerId, PageQuery page) {
            return real.findByCustomer(customerId, page);
        }
    }
}
