package com.joaofsdev.scheduling.shared.outbox;

import static org.assertj.core.api.Assertions.assertThat;

import com.joaofsdev.scheduling.shared.messaging.MessagingConfig;
import com.joaofsdev.scheduling.support.IntegrationTest;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Several relay instances running at the same time (several app instances, or a slow run
 * overlapping the next) must publish every event exactly once. FOR UPDATE SKIP LOCKED gives each
 * run rows no other run holds. Here 4 relays start together on 200 events, and a test queue
 * catches everything they publish.
 */
class OutboxRelayConcurrencyIntegrationTest extends IntegrationTest {

    private static final int EVENTS = 200;
    private static final int RELAYS = 4;
    private static final String TEST_QUEUE = "test.relay-check";

    @Autowired
    private OutboxRelay relay;

    @Autowired
    private OutboxWriter outboxWriter;

    @Autowired
    private TransactionTemplate transactions;

    @Autowired
    private AmqpAdmin amqpAdmin;

    @Autowired
    private RabbitTemplate rabbit;

    @Autowired
    private TopicExchange eventsExchange;

    @BeforeEach
    void declareTestQueue() {
        Queue queue = new Queue(TEST_QUEUE, false, false, false); // not auto-delete: deleted in @AfterEach
        amqpAdmin.declareQueue(queue);
        Binding binding = BindingBuilder.bind(queue).to(eventsExchange).with("test.#");
        amqpAdmin.declareBinding(binding);
    }

    @AfterEach
    void deleteTestQueue() {
        amqpAdmin.deleteQueue(TEST_QUEUE);
    }

    @Test
    void shouldPublishEveryEventExactlyOnceWhenRelaysRunInParallel() throws Exception {
        Set<UUID> written = new HashSet<>();
        transactions.executeWithoutResult(status -> {
            for (int i = 0; i < EVENTS; i++) {
                written.add(outboxWriter.append("test", UUID.randomUUID(), "test.relay-check", Map.of("n", i)));
            }
        });

        CountDownLatch start = new CountDownLatch(1);
        List<Future<Integer>> runs = new ArrayList<>();
        try (ExecutorService executor = Executors.newFixedThreadPool(RELAYS)) {
            for (int i = 0; i < RELAYS; i++) {
                runs.add(executor.submit(() -> {
                    start.await();
                    int published = 0;
                    for (int batch = relay.publishPending(); batch > 0; batch = relay.publishPending()) {
                        published += batch;
                    }
                    return published;
                }));
            }
            start.countDown();
        }
        int totalPublished = 0;
        for (Future<Integer> run : runs) {
            totalPublished += run.get();
        }

        List<String> receivedIds = drain(TEST_QUEUE);
        assertThat(totalPublished).isEqualTo(EVENTS);
        assertThat(receivedIds).hasSize(EVENTS).doesNotHaveDuplicates();
        assertThat(receivedIds).map(UUID::fromString).containsExactlyInAnyOrderElementsOf(written);
        // Each row was attempted exactly once: no two relays ever held the same row.
        assertThat(jdbc.queryForList("SELECT DISTINCT attempts FROM outbox_event", Integer.class)).containsExactly(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM outbox_event WHERE published_at IS NULL", Integer.class))
                .isZero();
    }

    private List<String> drain(String queue) {
        List<String> ids = new ArrayList<>();
        for (Message message = rabbit.receive(queue, 2_000); message != null; message = rabbit.receive(queue, 500)) {
            ids.add(message.getMessageProperties().getMessageId());
        }
        return ids;
    }
}
