package com.joaofsdev.scheduling.booking.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.joaofsdev.scheduling.shared.error.BusinessRuleException;
import com.joaofsdev.scheduling.shared.error.ConflictException;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class BookingTest {

    private static final Instant START = Instant.parse("2030-01-08T13:00:00Z");
    private static final UUID PROVIDER = UUID.randomUUID();
    private static final UUID CUSTOMER = UUID.randomUUID();

    private final Booking booking = Booking.confirm(PROVIDER, UUID.randomUUID(), CUSTOMER,
            new TimeSlot(START, START.plusSeconds(3600)), START.minusSeconds(86_400));

    @Test
    void shouldStartConfirmedAndUnsaved() {
        assertThat(booking.status()).isEqualTo(BookingStatus.CONFIRMED);
        assertThat(booking.version()).isNull();
    }

    @Test
    void shouldCancelBeforeItStarts() {
        booking.cancel(START.minusSeconds(1));

        assertThat(booking.status()).isEqualTo(BookingStatus.CANCELLED);
    }

    @Test
    void shouldRejectCancellingTwice() {
        booking.cancel(START.minusSeconds(60));

        assertThatThrownBy(() -> booking.cancel(START.minusSeconds(30)))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("already cancelled");
    }

    @Test
    void shouldRejectCancellingOnceItHasStarted() {
        assertThatThrownBy(() -> booking.cancel(START))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("already started");
    }

    @Test
    void shouldInvolveOnlyItsCustomerAndProvider() {
        assertThat(booking.involves(CUSTOMER)).isTrue();
        assertThat(booking.involves(PROVIDER)).isTrue();
        assertThat(booking.involves(UUID.randomUUID())).isFalse();
    }

    @Test
    void shouldTreatTimeSlotsAsHalfOpen() {
        TimeSlot morning = new TimeSlot(START, START.plusSeconds(3600));
        TimeSlot next = new TimeSlot(START.plusSeconds(3600), START.plusSeconds(7200));
        TimeSlot overlapping = new TimeSlot(START.plusSeconds(1800), START.plusSeconds(5400));

        assertThat(morning.overlaps(next)).isFalse();
        assertThat(morning.overlaps(overlapping)).isTrue();
    }
}
