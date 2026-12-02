package com.joaofsdev.scheduling.auth.application.port.out;

import com.joaofsdev.scheduling.auth.domain.UserAccount;
import java.time.Instant;

/** Issues short-lived, signed access tokens (JWT in the adapter). */
public interface AccessTokenIssuer {

    AccessToken issue(UserAccount account);

    record AccessToken(String value, Instant expiresAt) {
    }
}
