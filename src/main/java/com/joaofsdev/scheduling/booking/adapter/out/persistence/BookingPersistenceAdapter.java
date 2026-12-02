package com.joaofsdev.scheduling.booking.adapter.out.persistence;

import com.joaofsdev.scheduling.booking.application.port.out.BookingRepository;
import com.joaofsdev.scheduling.booking.domain.Booking;
import com.joaofsdev.scheduling.booking.domain.SlotAlreadyTakenException;
import com.joaofsdev.scheduling.booking.domain.TimeSlot;
import com.joaofsdev.scheduling.shared.error.ConflictException;
import com.joaofsdev.scheduling.shared.paging.PageQuery;
import com.joaofsdev.scheduling.shared.paging.PageResult;
import com.joaofsdev.scheduling.shared.persistence.ConstraintViolations;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Component;

@Component
class BookingPersistenceAdapter implements BookingRepository {

    private static final String NO_OVERLAP = "booking_no_overlap";

    private final BookingJpaRepository repository;

    BookingPersistenceAdapter(BookingJpaRepository repository) {
        this.repository = repository;
    }

    /**
     * saveAndFlush sends the INSERT now, so the exclusion constraint is evaluated here and its
     * violation (SQLState 23P01) can be translated. With a plain save() the INSERT would only run
     * at commit, outside this method.
     */
    @Override
    public void insert(Booking booking) {
        try {
            repository.saveAndFlush(BookingJpaEntity.fromDomain(booking));
        } catch (DataIntegrityViolationException ex) {
            if (ConstraintViolations.isViolationOf(ex, NO_OVERLAP)) {
                throw new SlotAlreadyTakenException(booking.startAt(), booking.endAt());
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
