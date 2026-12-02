package com.joaofsdev.scheduling.notification.adapter.in.messaging;

import com.joaofsdev.scheduling.shared.messaging.MessagingConfig;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * The notification module's queue and its dead letter queue.
 *
 * <pre>
 * slotguard.events --booking.*--> notification.booking-events
 *                                      | rejected after the last retry
 *                                      v
 * slotguard.events.dlx --notification.booking-events--> notification.booking-events.dlq
 * </pre>
 *
 * Messages in the DLQ wait there for a person to look at them (and, once the cause is fixed, to move
 * them back, e.g. with the RabbitMQ management UI's "move messages").
 */
@Configuration
public class NotificationQueues {

    public static final String BOOKING_EVENTS = "notification.booking-events";
    public static final String BOOKING_EVENTS_DLQ = "notification.booking-events.dlq";

    @Bean
    Queue bookingEventsQueue() {
        return QueueBuilder.durable(BOOKING_EVENTS)
                .deadLetterExchange(MessagingConfig.DEAD_LETTERS)
                .deadLetterRoutingKey(BOOKING_EVENTS)
                .build();
    }

    @Bean
    Queue bookingEventsDeadLetterQueue() {
        return QueueBuilder.durable(BOOKING_EVENTS_DLQ).build();
    }

    @Bean
    Binding bookingEventsBinding(Queue bookingEventsQueue, TopicExchange eventsExchange) {
        return BindingBuilder.bind(bookingEventsQueue).to(eventsExchange).with("booking.*");
    }

    @Bean
    Binding bookingEventsDeadLetterBinding(Queue bookingEventsDeadLetterQueue, TopicExchange deadLetterExchange) {
        return BindingBuilder.bind(bookingEventsDeadLetterQueue).to(deadLetterExchange).with(BOOKING_EVENTS);
    }
}
