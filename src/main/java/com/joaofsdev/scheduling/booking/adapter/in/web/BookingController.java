package com.joaofsdev.scheduling.booking.adapter.in.web;

import com.joaofsdev.scheduling.booking.application.port.in.BookingUseCase;
import com.joaofsdev.scheduling.booking.application.port.in.BookingUseCase.BookCommand;
import com.joaofsdev.scheduling.booking.domain.Booking;
import com.joaofsdev.scheduling.shared.security.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/bookings")
@Tag(name = "Bookings")
class BookingController {

    private final BookingUseCase bookings;

    BookingController(BookingUseCase bookings) {
        this.bookings = bookings;
    }

    @PostMapping
    @Operation(summary = "Book a slot (CUSTOMER)")
    @ApiResponse(responseCode = "201", description = "Booked; Location points to GET /api/v1/bookings/{id}")
    @ApiResponse(responseCode = "409", description = "The slot was taken by another booking (slot-already-taken)")
    @ApiResponse(responseCode = "422", description = "In the past, or outside the provider's availability")
    ResponseEntity<BookingResponse> book(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody BookingRequest request) {
        Booking booking = bookings.book(new BookCommand(
                CurrentUser.id(jwt), request.offeringId(), request.startAt().toInstant()));
        // Relative reference (RFC 9110 allows it): stays correct behind a proxy, with no forwarded-header setup.
        URI location = URI.create("/api/v1/bookings/" + booking.id());
        return ResponseEntity.created(location).body(BookingResponse.from(booking));
    }

    @GetMapping("/{bookingId}")
    @Operation(summary = "Get a booking (its customer or its provider)")
    @ApiResponse(responseCode = "404", description = "Does not exist, or the caller is not part of it (booking-not-found)")
    BookingResponse get(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID bookingId) {
        return BookingResponse.from(bookings.get(CurrentUser.id(jwt), bookingId));
    }

    @PostMapping("/{bookingId}/cancel")
    @Operation(summary = "Cancel a booking (its customer or its provider)",
            description = "Frees the slot: a new booking for the same time becomes possible.")
    @ApiResponse(responseCode = "404", description = "Does not exist, or the caller is not part of it (booking-not-found)")
    @ApiResponse(responseCode = "409",
            description = "Already cancelled, already started, or changed by a concurrent request")
    BookingResponse cancel(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID bookingId) {
        return BookingResponse.from(bookings.cancel(CurrentUser.id(jwt), bookingId));
    }
}
