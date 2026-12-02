package com.joaofsdev.scheduling.provider.adapter.in.web;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.joaofsdev.scheduling.provider.domain.AvailabilityWindow;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import java.time.DayOfWeek;
import java.time.LocalTime;

/**
 * One weekly window in the provider's local time, e.g. {"dayOfWeek":"MONDAY","start":"09:00","end":"12:00"}.
 * Times are minute-precision "HH:mm" in both directions.
 */
record AvailabilityWindowDto(
        @NotNull
        @Schema(example = "MONDAY")
        DayOfWeek dayOfWeek,

        @NotNull
        @JsonFormat(pattern = "HH:mm")
        @Schema(type = "string", pattern = "HH:mm", example = "09:00")
        LocalTime start,

        @NotNull
        @JsonFormat(pattern = "HH:mm")
        @Schema(type = "string", pattern = "HH:mm", example = "12:00")
        LocalTime end) {

    static AvailabilityWindowDto from(AvailabilityWindow window) {
        return new AvailabilityWindowDto(window.dayOfWeek(), window.start(), window.end());
    }

    AvailabilityWindow toDomain() {
        return new AvailabilityWindow(dayOfWeek, start, end);
    }
}
