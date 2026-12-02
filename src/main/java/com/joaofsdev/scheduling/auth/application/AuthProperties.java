package com.joaofsdev.scheduling.auth.application;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Settings bound from {@code slotguard.auth.*}.
 *
 * @param refreshTokenTtl how long a refresh token stays valid if unused
 * @param bcryptStrength  BCrypt cost factor (log2 of the number of rounds)
 */
@ConfigurationProperties("slotguard.auth")
public record AuthProperties(Duration refreshTokenTtl, int bcryptStrength) {
}
