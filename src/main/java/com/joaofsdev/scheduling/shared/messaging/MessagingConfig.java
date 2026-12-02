package com.joaofsdev.scheduling.shared.messaging;

import org.springframework.amqp.core.TopicExchange;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * The two exchanges every module shares. Queues belong to the consumers that read them and are
 * declared in their modules (see the notification module).
 *
 * <ul>
 *   <li>{@value #EVENTS}: the outbox relay publishes every event here, routing key = event type
 *       (e.g. {@code booking.confirmed}). Topic, so a consumer can bind to {@code booking.*}.</li>
 *   <li>{@value #DEAD_LETTERS}: where queues send messages that failed every retry.</li>
 * </ul>
 * Both durable: they survive a broker restart (RabbitAdmin declares them on startup).
 */
@Configuration
public class MessagingConfig {

    public static final String EVENTS = "slotguard.events";
    public static final String DEAD_LETTERS = "slotguard.events.dlx";

    @Bean
    TopicExchange eventsExchange() {
        return new TopicExchange(EVENTS, true, false);
    }

    @Bean
    TopicExchange deadLetterExchange() {
        return new TopicExchange(DEAD_LETTERS, true, false);
    }
}
