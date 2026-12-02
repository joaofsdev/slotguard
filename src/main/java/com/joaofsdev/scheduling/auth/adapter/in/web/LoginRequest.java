package com.joaofsdev.scheduling.auth.adapter.in.web;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

record LoginRequest(
        @NotBlank @Size(max = 320) @Schema(example = "ana@example.com") String email,
        @NotBlank @Size(max = 200) @Schema(example = "correct-horse-battery") String password) {
}
