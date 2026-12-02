package com.joaofsdev.scheduling.booking.adapter.in.web;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Body of POST /bookings. Only the start is sent: the end is computed from the offering's
 * duration, so a booking with the wrong length cannot even be requested.
 *
 * <p>startAt is an OffsetDateTime so clients may send either UTC ("2030-01-08T13:00:00Z") or a
 * local time with its offset ("2030-01-08T10:00:00-03:00"); both mean the same instant.
 */
record BookingRequest(
        @NotNull UUID offeringId,
        @NotNull @Schema(example = "2030-01-08T10:00:00-03:00") OffsetDateTime startAt) {
}
