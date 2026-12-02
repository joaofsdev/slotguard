package com.joaofsdev.scheduling.auth.adapter.in.web;

import com.joaofsdev.scheduling.auth.domain.Role;
import com.joaofsdev.scheduling.auth.domain.UserAccount;
import java.util.UUID;

/** Never includes the password hash. */
record RegisteredUserResponse(UUID id, String email, Role role) {

    static RegisteredUserResponse from(UserAccount account) {
        return new RegisteredUserResponse(account.id(), account.email(), account.role());
    }
}
