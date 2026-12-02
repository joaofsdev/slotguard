package com.joaofsdev.scheduling.auth.domain;

/** Each account has exactly one role. It goes into the access token's "roles" claim. */
public enum Role {
    PROVIDER,
    CUSTOMER
}
