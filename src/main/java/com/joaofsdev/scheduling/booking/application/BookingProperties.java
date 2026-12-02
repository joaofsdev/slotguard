package com.joaofsdev.scheduling.booking.application;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Settings bound from {@code slotguard.booking.*}.
 *
 * @param slotStep distance between two possible start times inside a window (15 min by default)
 */
@ConfigurationProperties("slotguard.booking")
public record BookingProperties(Duration slotStep) {
}
