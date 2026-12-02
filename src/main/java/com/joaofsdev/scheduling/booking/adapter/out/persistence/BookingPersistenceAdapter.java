package com.joaofsdev.scheduling.booking.adapter.out.persistence;

import com.joaofsdev.scheduling.booking.application.port.out.BookingRepository;
import com.joaofsdev.scheduling.booking.domain.Booking;
import com.joaofsdev.scheduling.booking.domain.SlotAlreadyTakenException;
import com.joaofsdev.scheduling.booking.domain.TimeSlot;
import com.joaofsdev.scheduling.shared.error.ConflictException;
import com.joaofsdev.scheduling.shared.error.TemporarilyUnavailableException;
import com.joaofsdev.scheduling.shared.paging.PageQuery;
import com.joaofsdev.scheduling.shared.paging.PageResult;
import com.joaofsdev.scheduling.shared.persistence.AdvisoryLockNamespaces;
import com.joaofsdev.scheduling.shared.persistence.ConstraintViolations;
import com.joaofsdev.scheduling.shared.persistence.LockFailures;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Component;

@Component
class BookingPersistenceAdapter implements BookingRepository {

    private static final String NO_OVERLAP = "booking_no_overlap";
    private static final Duration RETRY_AFTER = Duration.ofSeconds(1);

    private final BookingJpaRepository repository;

    BookingPersistenceAdapter(BookingJpaRepository repository) {
        this.repository = repository;
    }

    /**
     * The exclusion constraint decides who gets the time; this method only makes the decision clean.
     *
     * <p>1. Lock: inserts for the same provider queue up, one transaction at a time. Without it,
     * PostgreSQL can deadlock: each INSERT adds its index entry and only then looks for conflicts, so
     * two simultaneous overlapping INSERTs see each other's uncommitted entry and wait for each
     * other. PostgreSQL breaks that after deadlock_timeout (1 s) by aborting one, and with 50
     * simultaneous requests this repeated for ~39 s and ended in HTTP 500s (README, "Numbers").
     * Other providers are not affected. The lock is not the guarantee: without the constraint, two
     * queued inserts would still both succeed.
     *
     * <p>2. saveAndFlush sends the INSERT now, so the constraint is evaluated here and its violation
     * (SQLState 23P01) can be translated. With a plain save() the INSERT would only run at commit.
     *
     * <p>3. Lock waits are capped at 2 seconds. A lock timeout (55P03) or a deadlock (40P01) says
     * nothing about the slot, only that the database was busy: the client gets 503 and may retry.
     * Order inside the transaction: lock timeout, advisory lock, booking INSERT (later: outbox INSERT).
     */
    @Override
    public void insert(Booking booking) {
        try {
            repository.limitLockWaitsTo2Seconds();
            repository.lockBookingsOfProvider(AdvisoryLockNamespaces.BOOKING_INSERT, booking.providerId());
            repository.saveAndFlush(BookingJpaEntity.fromDomain(booking));
        } catch (DataIntegrityViolationException ex) {
            if (ConstraintViolations.isViolationOf(ex, NO_OVERLAP)) {
                throw new SlotAlreadyTakenException(booking.startAt(), booking.endAt());
            }
            throw ex;
        } catch (DataAccessException ex) {
            if (LockFailures.isLockFailure(ex)) {
                throw new TemporarilyUnavailableException(
                        "Too many simultaneous bookings for this provider; try again in a moment",
                        RETRY_AFTER, ex);
            }
            throw ex;
        }
    }

    @Override
    public void update(Booking booking) {
        try {
            repository.saveAndFlush(BookingJpaEntity.fromDomain(booking));
        } catch (OptimisticLockingFailureException ex) {
            throw new ConflictException("booking-modified-concurrently",
                    "Booking %s was changed by another request; reload and try again".formatted(booking.id()));
        }
    }

    @Override
    public Optional<Booking> findById(UUID id) {
        return repository.findById(id).map(BookingJpaEntity::toDomain);
    }

    @Override
    public List<TimeSlot> findConfirmedOverlapping(UUID providerId, Instant from, Instant to) {
        return repository.findConfirmedOverlapping(providerId, from, to).stream()
                .map(BookingJpaEntity::time)
                .toList();
    }

    @Override
    public PageResult<Booking> findByProviderStartingBetween(UUID providerId, Instant from, Instant to,
                                                             PageQuery page) {
        Page<BookingJpaEntity> result = repository.findByProviderIdAndStartAtGreaterThanEqualAndStartAtLessThan(
                providerId, from, to, PageRequest.of(page.page(), page.size(), Sort.by("startAt").ascending()));
        return toPageResult(result, page);
    }

    @Override
    public PageResult<Booking> findByCustomer(UUID customerId, PageQuery page) {
        Page<BookingJpaEntity> result = repository.findByCustomerId(
                customerId, PageRequest.of(page.page(), page.size(), Sort.by("startAt").descending()));
        return toPageResult(result, page);
    }

    private static PageResult<Booking> toPageResult(Page<BookingJpaEntity> result, PageQuery page) {
        return new PageResult<>(result.getContent().stream().map(BookingJpaEntity::toDomain).toList(),
                page.page(), page.size(), result.getTotalElements());
    }
}
