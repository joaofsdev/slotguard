package com.joaofsdev.scheduling.provider.adapter.in.web;

import com.joaofsdev.scheduling.provider.domain.WeeklyAvailability;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

/** Request and response body of /providers/me/availability: the complete weekly schedule. */
record AvailabilityDto(@NotNull @Size(max = 50) List<@Valid @NotNull AvailabilityWindowDto> windows) {

    static AvailabilityDto from(WeeklyAvailability availability) {
        return new AvailabilityDto(availability.windows().stream().map(AvailabilityWindowDto::from).toList());
    }
}
