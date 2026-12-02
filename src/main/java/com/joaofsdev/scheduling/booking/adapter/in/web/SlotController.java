package com.joaofsdev.scheduling.booking.adapter.in.web;

import com.joaofsdev.scheduling.booking.application.port.in.FindSlotsUseCase;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Public: anyone can see a provider's free slots before signing up. */
@RestController
@Tag(name = "Slots")
@SecurityRequirements
class SlotController {

    private final FindSlotsUseCase slots;

    SlotController(FindSlotsUseCase slots) {
        this.slots = slots;
    }

    @GetMapping("/api/v1/providers/{slug}/slots")
    @Operation(summary = "Free slots of an offering on a date",
            description = "date is a calendar day in the provider's time zone. Confirmed bookings are already excluded.")
    SlotsResponse freeSlots(
            @PathVariable String slug,
            @RequestParam UUID offeringId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
            @Parameter(example = "2030-01-08") LocalDate date) {
        return SlotsResponse.from(slots.findFreeSlots(slug, offeringId, date));
    }
}
