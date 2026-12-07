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
 *
 * <p>The examples form one working flow with the other request examples (a Monday 09:00-12:00
 * window, a 30-minute offering); SwaggerExamplesIntegrationTest books with them.
 */
record BookingRequest(
        @NotNull @Schema(description = "From GET /api/v1/providers/{slug}/offerings") UUID offeringId,
        @NotNull @Schema(example = "2030-01-07T10:00:00-03:00", description = "A startAt listed by the slots endpoint")
        OffsetDateTime startAt) {
}
