package com.joaofsdev.scheduling.booking.application;

import com.joaofsdev.scheduling.booking.application.port.in.BookingUseCase;
import com.joaofsdev.scheduling.booking.application.port.out.BookingEventPublisher;
import com.joaofsdev.scheduling.booking.application.port.out.BookingMetrics;
import com.joaofsdev.scheduling.booking.application.port.out.BookingRepository;
import com.joaofsdev.scheduling.booking.domain.Booking;
import com.joaofsdev.scheduling.booking.domain.BookingEvent;
import com.joaofsdev.scheduling.booking.domain.SlotAlreadyTakenException;
import com.joaofsdev.scheduling.booking.domain.SlotCalculator;
import com.joaofsdev.scheduling.booking.domain.TimeSlot;
import com.joaofsdev.scheduling.provider.application.port.in.ProviderScheduleQuery;
import com.joaofsdev.scheduling.provider.application.port.in.ProviderScheduleQuery.ProviderSchedule;
import com.joaofsdev.scheduling.provider.domain.Offering;
import com.joaofsdev.scheduling.shared.error.BusinessRuleException;
import com.joaofsdev.scheduling.shared.error.ResourceNotFoundException;
import com.joaofsdev.scheduling.shared.observability.Spans;
import com.joaofsdev.scheduling.shared.paging.PageQuery;
import com.joaofsdev.scheduling.shared.paging.PageResult;
import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.Tracer;
import io.opentelemetry.context.Scope;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class BookingService implements BookingUseCase {

    private static final AttributeKey<String> BOOKING_ID = AttributeKey.stringKey("booking.id");
    private static final AttributeKey<String> PROVIDER_ID = AttributeKey.stringKey("provider.id");
    private static final AttributeKey<String> OFFERING_ID = AttributeKey.stringKey("offering.id");

    private final BookingRepository bookings;
    private final BookingEventPublisher events;
    private final BookingMetrics metrics;
    private final ProviderScheduleQuery schedules;
    private final SlotCalculator calculator;
    private final Clock clock;
    private final Tracer tracer;

    public BookingService(BookingRepository bookings, BookingEventPublisher events, BookingMetrics metrics,
                          ProviderScheduleQuery schedules, BookingProperties properties, Clock clock, Tracer tracer) {
        this.bookings = bookings;
        this.events = events;
        this.metrics = metrics;
        this.schedules = schedules;
        this.calculator = new SlotCalculator(properties.slotStep());
        this.clock = clock;
        this.tracer = tracer;
    }

    /**
     * Validates the business rules (offering exists, not in the past, inside the provider's
     * availability), then inserts. Whether the time is still FREE is deliberately not checked here:
     * between such a check and the insert another request could take the slot. The insert is the
     * check: the exclusion constraint rejects an overlap atomically, and the adapter turns that
     * into SlotAlreadyTakenException (409).
     *
     * <p>Order inside the transaction: provider lock and booking INSERT (in the repository), then the
     * outbox INSERT. Both rows commit together or not at all; nothing is sent to RabbitMQ here.
     *
     * <p>Traced as {@code booking.create} (ids only). The outbox saves this span as the parent of
     * the event's publication, so the notification shows up in the same trace.
     */
    @Override
    @Transactional
    public Booking book(BookCommand command) {
        Span span = tracer.spanBuilder("booking.create").startSpan();
        try (Scope ignored = span.makeCurrent()) {
            Offering offering = schedules.activeOffering(command.offeringId());
            span.setAttribute(OFFERING_ID, offering.id().toString());
            span.setAttribute(PROVIDER_ID, offering.providerId().toString());
            ProviderSchedule schedule = schedules.scheduleById(offering.providerId());
            Instant now = clock.instant();

            if (!command.startAt().isAfter(now)) {
                throw new BusinessRuleException("start-in-the-past", "A booking must start in the future");
            }
            TimeSlot requested = requireOfferedSlot(schedule, offering, command.startAt());

            Booking booking = Booking.confirm(offering.providerId(), offering.id(), command.customerId(), requested,
                    now);
            span.setAttribute(BOOKING_ID, booking.id().toString());
            insert(booking);
            events.publish(BookingEvent.confirmed(booking, schedule.provider().timeZone(), now));
            metrics.bookingCreated();
            return booking;
        } catch (RuntimeException ex) {
            Spans.recordFailure(span, ex);
            throw ex;
        } finally {
            span.end();
        }
    }

    private void insert(Booking booking) {
        try {
            bookings.insert(booking);
        } catch (SlotAlreadyTakenException ex) {
            metrics.slotConflict();
            throw ex;
        }
    }

    @Override
    @Transactional(readOnly = true)
    public Booking get(UUID userId, UUID bookingId) {
        return findVisibleTo(userId, bookingId);
    }

    @Override
    @Transactional
    public Booking cancel(UUID userId, UUID bookingId) {
        Booking booking = findVisibleTo(userId, bookingId);
        Instant now = clock.instant();
        booking.cancel(now);
        bookings.update(booking);
        ZoneId providerZone = schedules.scheduleById(booking.providerId()).provider().timeZone();
        events.publish(BookingEvent.cancelled(booking, providerZone, now));
        return booking;
    }

    @Override
    @Transactional(readOnly = true)
    public PageResult<Booking> listForProvider(UUID providerId, Instant from, Instant to, PageQuery page) {
        if (!to.isAfter(from)) {
            throw new BusinessRuleException("invalid-time-range", "'to' must be after 'from'");
        }
        return bookings.findByProviderStartingBetween(providerId, from, to, page);
    }

    @Override
    @Transactional(readOnly = true)
    public PageResult<Booking> listForCustomer(UUID customerId, PageQuery page) {
        return bookings.findByCustomer(customerId, page);
    }

    /**
     * Someone else's booking answers 404, exactly like a booking that does not exist, so a caller
     * cannot learn which ids are real by trying them.
     */
    private Booking findVisibleTo(UUID userId, UUID bookingId) {
        return bookings.findById(bookingId)
                .filter(found -> found.involves(userId))
                .orElseThrow(() -> new ResourceNotFoundException("Booking", bookingId));
    }

    /**
     * The requested start must be one of the slots the calculator offers for that day (on the grid
     * and fully inside an availability window). The slot's end comes from the offering's duration.
     */
    private TimeSlot requireOfferedSlot(ProviderSchedule schedule, Offering offering, Instant startAt) {
        ZoneId zone = schedule.provider().timeZone();
        LocalDate localDate = startAt.atZone(zone).toLocalDate();
        return calculator.candidateSlots(localDate, zone, schedule.availability().windows(), offering.duration())
                .stream()
                .filter(slot -> slot.start().equals(startAt))
                .findFirst()
                .orElseThrow(() -> new BusinessRuleException("outside-availability",
                        "The provider does not offer this offering at %s".formatted(startAt)));
    }
}
