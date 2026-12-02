package com.joaofsdev.scheduling.auth.application.port.in;

import com.joaofsdev.scheduling.auth.domain.Role;
import com.joaofsdev.scheduling.auth.domain.UserAccount;
import java.time.Instant;

/** Registration, login and token refresh. */
public interface AuthUseCase {

    /** Creates the account and its provider or customer profile, atomically. */
    UserAccount register(RegisterCommand command);

    AuthTokens login(String email, String password);

    /** Exchanges a refresh token for a new access token and a new refresh token (rotation). */
    AuthTokens refresh(String refreshToken);

    /** timeZone and slug are only used (and required) for providers. */
    record RegisterCommand(String email, String password, Role role, String name, String timeZone, String slug) {
    }

    /** refreshToken is the raw value: it exists only in this response, the database keeps its hash. */
    record AuthTokens(String accessToken, Instant accessTokenExpiresAt, String refreshToken,
                      Instant refreshTokenExpiresAt) {
    }
}
