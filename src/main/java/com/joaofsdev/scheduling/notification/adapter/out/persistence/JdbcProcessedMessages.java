package com.joaofsdev.scheduling.notification.adapter.out.persistence;

import com.joaofsdev.scheduling.notification.application.port.out.ProcessedMessages;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Plain SQL on purpose: "insert unless it exists, and tell me which happened" is one statement in
 * PostgreSQL, with no race between a check and an insert.
 */
@Component
class JdbcProcessedMessages implements ProcessedMessages {

    private final JdbcClient jdbc;

    JdbcProcessedMessages(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean markProcessed(UUID messageId, Instant processedAt) {
        int inserted = jdbc.sql("""
                        INSERT INTO processed_message (message_id, processed_at)
                        VALUES (:messageId, :processedAt)
                        ON CONFLICT (message_id) DO NOTHING
                        """)
                .param("messageId", messageId)
                .param("processedAt", processedAt.atOffset(ZoneOffset.UTC))
                .update();
        return inserted == 1;
    }
}
