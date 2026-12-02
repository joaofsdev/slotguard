package com.joaofsdev.scheduling.auth.domain;

import com.joaofsdev.scheduling.shared.error.UnauthenticatedException;

/**
 * A refresh token that was already used (and therefore revoked) was presented again. Either the
 * legitimate client or an attacker holds a copy; the server cannot tell which, so every token of
 * the family is revoked and the user must log in again.
 */
public class RefreshTokenReusedException extends UnauthenticatedException {

    public RefreshTokenReusedException() {
        super("refresh-token-reused", "Refresh token was already used; please log in again");
    }
}
