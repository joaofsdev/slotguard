package com.joaofsdev.scheduling.auth.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class RefreshTokenTest {

    private static final Instant NOW = Instant.parse("2030-01-07T12:00:00Z");
    private static final Duration TTL = Duration.ofDays(14);

    private final RefreshToken token = RefreshToken.issue(UUID.randomUUID(), UUID.randomUUID(), "a".repeat(64), NOW, TTL);

    @Test
    void shouldBeValidUntilJustBeforeExpiry() {
        assertThat(token.isExpired(NOW.plus(TTL).minusMillis(1))).isFalse();
    }

    @Test
    void shouldBeExpiredExactlyAtExpiry() {
        assertThat(token.isExpired(NOW.plus(TTL))).isTrue();
    }

    @Test
    void shouldKeepFirstRevocationTime() {
        token.revoke(NOW.plusSeconds(1));
        token.revoke(NOW.plusSeconds(2));

        assertThat(token.isRevoked()).isTrue();
        assertThat(token.revokedAt()).isEqualTo(NOW.plusSeconds(1));
    }
}
