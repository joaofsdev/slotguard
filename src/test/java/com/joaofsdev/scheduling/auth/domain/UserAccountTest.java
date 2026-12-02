package com.joaofsdev.scheduling.auth.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import org.junit.jupiter.api.Test;

class UserAccountTest {

    @Test
    void shouldStoreEmailTrimmedAndLowerCase() {
        UserAccount account = UserAccount.register("  Ana.Souza@Example.COM ", "hash", Role.CUSTOMER, Instant.EPOCH);

        assertThat(account.email()).isEqualTo("ana.souza@example.com");
    }
}
