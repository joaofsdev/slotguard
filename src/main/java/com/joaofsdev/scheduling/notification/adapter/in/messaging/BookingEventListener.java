package com.joaofsdev.scheduling.notification.adapter.in.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.joaofsdev.scheduling.notification.application.port.in.HandleBookingEventUseCase;
import com.joaofsdev.scheduling.notification.application.port.in.HandleBookingEventUseCase.BookingEventReceived;
import com.joaofsdev.scheduling.notification.application.port.in.HandleBookingEventUseCase.Outcome;
import com.joaofsdev.scheduling.notification.domain.NotificationType;
import java.io.IOException;
import java.time.Instant;
import java.time.ZoneId;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

/**
 * Reads booking events from RabbitMQ. Acknowledgement is automatic: returning normally acks the
 * message (after the use case's transaction has committed); throwing makes the container retry it
 * (application.yml: 4 attempts) and then reject it into the dead letter queue.
 */
@Component
class BookingEventListener {

    private static final Logger log = LoggerFactory.getLogger(BookingEventListener.class);

    private final HandleBookingEventUseCase useCase;
    private final ObjectMapper objectMapper;

    BookingEventListener(HandleBookingEventUseCase useCase, ObjectMapper objectMapper) {
        this.useCase = useCase;
        this.objectMapper = objectMapper;
    }

    @RabbitListener(queues = NotificationQueues.BOOKING_EVENTS)
    void onBookingEvent(Message message) throws IOException {
        String eventType = message.getMessageProperties().getType();
        NotificationType type = switch (eventType == null ? "" : eventType) {
            case "booking.confirmed" -> NotificationType.BOOKING_CONFIRMED;
            case "booking.cancelled" -> NotificationType.BOOKING_CANCELLED;
            default -> null;
        };
        if (type == null) {
            log.info("Ignoring booking event of type {}: nothing to notify", eventType);
            return;
        }

        UUID messageId = UUID.fromString(message.getMessageProperties().getMessageId());
        Payload payload = objectMapper.readValue(message.getBody(), Payload.class);
        Outcome outcome = useCase.handle(new BookingEventReceived(messageId, type, payload.bookingId(),
                payload.customerId(), payload.startAt(), ZoneId.of(payload.providerTimeZone())));
        switch (outcome) {
            case DUPLICATE -> log.info("Message {} was already handled; acknowledged without notifying again",
                    messageId);
            case OUTDATED -> log.info("Message {} is a confirmation of booking {}, which was already cancelled; "
                    + "acknowledged without notifying", messageId, payload.bookingId());
            case SENT -> { }
        }
    }

    /** The fields of the booking event payload this module uses; unknown fields are ignored. */
    record Payload(UUID bookingId, UUID customerId, Instant startAt, String providerTimeZone) {
    }
}
