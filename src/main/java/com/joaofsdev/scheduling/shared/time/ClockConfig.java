package com.joaofsdev.scheduling.shared.time;

import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * The only source of "now" in the application. Everything that needs the current time receives
 * this Clock by injection, so tests can replace it with a controllable one and time-dependent
 * rules ("a booking cannot start in the past") are deterministic. An ArchUnit rule forbids calling
 * Instant.now() and similar methods anywhere else.
 */
@Configuration(proxyBeanMethods = false)
public class ClockConfig {

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }
}
