package com.joaofsdev.scheduling.booking.adapter.in.web;

import com.joaofsdev.scheduling.booking.application.port.in.BookingUseCase;
import com.joaofsdev.scheduling.booking.application.port.in.BookingUseCase.BookCommand;
import com.joaofsdev.scheduling.shared.security.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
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
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Book a slot (CUSTOMER)")
    @ApiResponse(responseCode = "409", description = "The slot was taken by another booking (slot-already-taken)")
    @ApiResponse(responseCode = "422", description = "In the past, or outside the provider's availability")
    BookingResponse book(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody BookingRequest request) {
        return BookingResponse.from(bookings.book(new BookCommand(
                CurrentUser.id(jwt), request.offeringId(), request.startAt().toInstant())));
    }

    @PostMapping("/{bookingId}/cancel")
    @Operation(summary = "Cancel a booking (its customer or its provider)",
            description = "Frees the slot: a new booking for the same time becomes possible.")
    BookingResponse cancel(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID bookingId) {
        return BookingResponse.from(bookings.cancel(CurrentUser.id(jwt), bookingId));
    }
}
