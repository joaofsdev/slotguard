package com.joaofsdev.scheduling.provider.adapter.in.web;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

/** Body of POST and PUT /providers/me/offerings. */
record OfferingRequest(
        @NotBlank @Size(max = 120)
        @Schema(example = "Haircut")
        String name,

        @NotNull @Min(15) @Max(720)
        @Schema(example = "30", description = "Multiple of 15 minutes (422 invalid-offering-duration otherwise)")
        Integer durationMinutes,

        @NotNull @DecimalMin("0.00") @Digits(integer = 10, fraction = 2)
        @Schema(example = "50.00")
        BigDecimal price) {
}
