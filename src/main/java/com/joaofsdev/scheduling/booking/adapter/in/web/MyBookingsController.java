package com.joaofsdev.scheduling.booking.adapter.in.web;

import com.joaofsdev.scheduling.booking.application.port.in.BookingUseCase;
import com.joaofsdev.scheduling.shared.paging.PageQuery;
import com.joaofsdev.scheduling.shared.security.CurrentUser;
import com.joaofsdev.scheduling.shared.web.PageResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.time.Instant;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Paginated booking lists of the authenticated user. Roles are enforced by SecurityConfig
 * (/providers/me/** PROVIDER, /customers/me/** CUSTOMER); the id always comes from the token.
 * Invalid page/size values are rejected with 400 by Spring's built-in method validation.
 */
@RestController
@Tag(name = "Bookings")
class MyBookingsController {

    private final BookingUseCase bookings;

    MyBookingsController(BookingUseCase bookings) {
        this.bookings = bookings;
    }

    @GetMapping("/api/v1/providers/me/bookings")
    @Operation(summary = "My bookings as a provider, starting in [from, to), oldest first")
    PageResponse<BookingResponse> forProvider(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam Instant from,
            @RequestParam Instant to,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(PageQuery.MAX_SIZE) int size) {
        return PageResponse.from(bookings
                .listForProvider(CurrentUser.id(jwt), from, to, new PageQuery(page, size))
                .map(BookingResponse::from));
    }

    @GetMapping("/api/v1/customers/me/bookings")
    @Operation(summary = "My bookings as a customer, newest first")
    PageResponse<BookingResponse> forCustomer(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(PageQuery.MAX_SIZE) int size) {
        return PageResponse.from(bookings
                .listForCustomer(CurrentUser.id(jwt), new PageQuery(page, size))
                .map(BookingResponse::from));
    }
}
