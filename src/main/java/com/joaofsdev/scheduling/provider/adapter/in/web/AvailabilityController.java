package com.joaofsdev.scheduling.provider.adapter.in.web;

import com.joaofsdev.scheduling.provider.application.port.in.ManageAvailabilityUseCase;
import com.joaofsdev.scheduling.shared.security.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/providers/me/availability")
@Tag(name = "Provider availability")
class AvailabilityController {

    private final ManageAvailabilityUseCase availability;

    AvailabilityController(ManageAvailabilityUseCase availability) {
        this.availability = availability;
    }

    @GetMapping
    @Operation(summary = "Get my weekly availability")
    AvailabilityDto get(@AuthenticationPrincipal Jwt jwt) {
        return AvailabilityDto.from(availability.get(CurrentUser.id(jwt)));
    }

    @PutMapping
    @Operation(summary = "Replace my weekly availability",
            description = "Times are in the provider's time zone. Windows on the same day must not overlap.")
    AvailabilityDto replace(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody AvailabilityDto request) {
        return AvailabilityDto.from(availability.replace(CurrentUser.id(jwt),
                request.windows().stream().map(AvailabilityWindowDto::toDomain).toList()));
    }
}
