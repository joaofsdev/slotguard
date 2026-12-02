package com.joaofsdev.scheduling.auth.adapter.in.web;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.joaofsdev.scheduling.auth.domain.Role;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Body of POST /auth/register. Providers also send timeZone and slug for their public profile. */
record RegisterRequest(
        @NotBlank @Email @Size(max = 320)
        @Schema(example = "ana@example.com")
        String email,

        // Final check (72 BYTES, BCrypt's limit) is PasswordPolicy; this gives early, per-field feedback.
        @NotBlank @Size(min = 8, max = 72)
        @Schema(example = "correct-horse-battery")
        String password,

        @NotNull
        @Schema(example = "PROVIDER")
        Role role,

        @NotBlank @Size(max = 120)
        @Schema(example = "Ana Souza")
        String name,

        @Size(max = 64)
        @Schema(description = "IANA time zone; required for providers", example = "America/Sao_Paulo")
        String timeZone,

        @Size(max = 80)
        @Schema(description = "Public URL id; required for providers", example = "ana-personal")
        String slug) {

    @JsonIgnore
    @Schema(hidden = true)
    @AssertTrue(message = "timeZone and slug are required for providers")
    public boolean isProviderProfileComplete() {
        return role != Role.PROVIDER || (hasText(timeZone) && hasText(slug));
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
