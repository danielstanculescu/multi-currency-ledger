package ch.daniel.ledger.messaging;

import ch.daniel.ledger.domain.OutboxEvent;
import ch.daniel.ledger.repository.OutboxEventRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.concurrent.TimeUnit;

/*
    Polls unpublished rows from outbox_events
    Publishes them synchronously to Kafka using aggregateId as the partition key (preserving pre-journal ordering)
 */
@Component
public class OutboxPublisher {

    private static final Logger log = LoggerFactory.getLogger(OutboxPublisher.class);
    public static final String PAYMENT_EVENTS_TOPIC = "ledger.payment.events";

    private final OutboxEventRepository outboxEventRepository;
    private final KafkaTemplate<String, String> kafkaTemplate;

    public OutboxPublisher(
            OutboxEventRepository outboxEventRepository,
            KafkaTemplate<String, String> kafkaTemplate
    ) {
        this.outboxEventRepository = outboxEventRepository;
        this.kafkaTemplate = kafkaTemplate;
    }

    @Scheduled(fixedDelayString = "${ledger.outbox.poll-interval-ms:500}")
    @Transactional
    public void publishPendingEvents() {
        List<OutboxEvent> pending = outboxEventRepository.findTop500ByPublishedFalseOrderByCreatedAtAsc();
        for (OutboxEvent event : pending) {
            try {
                kafkaTemplate.send(PAYMENT_EVENTS_TOPIC, event.getAggregateId(), event.getPayload()).get(5, TimeUnit.SECONDS);
                event.markPublished();
                log.info("Published outbox event id={} type={} to topic={}",
                        event.getId(), event.getEventType(), PAYMENT_EVENTS_TOPIC);
            } catch (Exception ex) {
                log.error("Failed to publish outbox event id={}, will retry on next poll", event.getId(), ex);
                break;
            }
        }
    }
}
