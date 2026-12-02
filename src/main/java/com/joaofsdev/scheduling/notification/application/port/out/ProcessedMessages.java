package com.joaofsdev.scheduling.notification.application.port.out;

import java.time.Instant;
import java.util.UUID;

public interface ProcessedMessages {

    /**
     * Records the message as handled, in the caller's transaction.
     *
     * @return false if it was already recorded (a duplicate delivery). If another transaction is
     *         recording the same id right now, this waits for it and then returns false.
     */
    boolean markProcessed(UUID messageId, Instant processedAt);
}
