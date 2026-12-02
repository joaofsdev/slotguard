package com.joaofsdev.scheduling.auth.adapter.in.web;

import com.joaofsdev.scheduling.auth.application.port.in.AuthUseCase;
import com.joaofsdev.scheduling.auth.application.port.in.AuthUseCase.AuthTokens;
import com.joaofsdev.scheduling.auth.application.port.in.AuthUseCase.RegisterCommand;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.time.Clock;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Public endpoints (no token needed): SecurityConfig permits /api/v1/auth/**. */
@RestController
@RequestMapping("/api/v1/auth")
@Tag(name = "Authentication")
@SecurityRequirements // removes the global bearer requirement from these operations in Swagger
class AuthController {

    private final AuthUseCase auth;
    private final Clock clock;

    AuthController(AuthUseCase auth, Clock clock) {
        this.auth = auth;
        this.clock = clock;
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Register a provider or a customer")
    RegisteredUserResponse register(@Valid @RequestBody RegisterRequest request) {
        return RegisteredUserResponse.from(auth.register(new RegisterCommand(
                request.email(), request.password(), request.role(), request.name(), request.timeZone(),
                request.slug())));
    }

    @PostMapping("/login")
    @Operation(summary = "Exchange e-mail and password for an access token and a refresh token")
    TokenResponse login(@Valid @RequestBody LoginRequest request) {
        AuthTokens tokens = auth.login(request.email(), request.password());
        return TokenResponse.from(tokens, clock.instant());
    }

    @PostMapping("/refresh")
    @Operation(summary = "Rotate a refresh token",
            description = "Each refresh token works once. Reusing one revokes the whole session.")
    TokenResponse refresh(@Valid @RequestBody RefreshRequest request) {
        return TokenResponse.from(auth.refresh(request.refreshToken()), clock.instant());
    }
}
