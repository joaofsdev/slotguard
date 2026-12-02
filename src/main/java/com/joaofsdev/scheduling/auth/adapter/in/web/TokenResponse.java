package com.joaofsdev.scheduling.auth.adapter.in.web;

import com.joaofsdev.scheduling.auth.application.port.in.AuthUseCase.AuthTokens;
import java.time.Duration;
import java.time.Instant;

/**
 * Response of login and refresh. expiresIn follows the OAuth 2.0 token response convention
 * (seconds until the access token expires).
 */
record TokenResponse(String accessToken, String tokenType, long expiresIn, String refreshToken,
                     Instant refreshTokenExpiresAt) {

    static TokenResponse from(AuthTokens tokens, Instant now) {
        long expiresIn = Duration.between(now, tokens.accessTokenExpiresAt()).toSeconds();
        return new TokenResponse(tokens.accessToken(), "Bearer", expiresIn, tokens.refreshToken(),
                tokens.refreshTokenExpiresAt());
    }
}
