package com.joaofsdev.scheduling.auth.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

class OpaqueTokensTest {

    @Test
    void shouldGenerate256BitUrlSafeTokens() {
        String token = OpaqueTokens.generate();

        // 32 bytes in base64 without padding = 43 characters from the URL-safe alphabet.
        assertThat(token).hasSize(43).matches("[A-Za-z0-9_-]+");
    }

    @Test
    void shouldNotRepeatTokens() {
        Set<String> tokens = new HashSet<>();
        for (int i = 0; i < 1_000; i++) {
            tokens.add(OpaqueTokens.generate());
        }
        assertThat(tokens).hasSize(1_000);
    }

    @Test
    void shouldHashDeterministicallyToKnownSha256() {
        // Reference value: echo -n "abc" | sha256sum
        assertThat(OpaqueTokens.sha256Hex("abc"))
                .isEqualTo("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
    }
}
