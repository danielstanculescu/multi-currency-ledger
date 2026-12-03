package ch.daniel.ledger.messaging;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.kafka.annotation.BackOff;
import org.springframework.kafka.annotation.DltHandler;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.annotation.RetryableTopic;
import org.springframework.kafka.retrytopic.DltStrategy;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

@Component
public class PaymentAuditConsumer {

    private static final Logger log = LoggerFactory.getLogger(PaymentAuditConsumer.class);
    private static final Duration DEDUP_TTL = Duration.ofHours(24);

    private final StringRedisTemplate redisTemplate;
    private final List<String> processedPayloads = new CopyOnWriteArrayList<>();
    private final List<String> deadLetterPayloads = new CopyOnWriteArrayList<>();

    public PaymentAuditConsumer(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    @RetryableTopic(
            attempts = "3",
            backOff = @BackOff(delay = 500, multiplier = 2.0),
            dltStrategy = DltStrategy.FAIL_ON_ERROR
    )
    @KafkaListener(topics = OutboxPublisher.PAYMENT_EVENTS_TOPIC, groupId = "ledger-audit-group")
    public void onPaymentSettled(
        @Header(KafkaHeaders.RECEIVED_KEY) String journalEntryId,
        String payload
    ) {
        if (payload.contains("\"simulatePoisonPill\":true")) {
            throw new IllegalStateException("Simulated downstream audit failure for journalEntryId=" + journalEntryId);
        }

        String dedupKey = "kafka:audit:processed:" + journalEntryId;
        Boolean firstTime = redisTemplate.opsForValue().setIfAbsent(dedupKey, "1", DEDUP_TTL);
        if (Boolean.FALSE.equals(firstTime)) {
            log.info("Skipping duplicate Kafka message for journalEntryId={}", journalEntryId);
            return;
        }

        processedPayloads.add(payload);
        log.info("Audit consumer processed settlement event key={} payload={}", journalEntryId, payload);
    }

    @DltHandler
    public void onDeadLetter(
            @Header(KafkaHeaders.RECEIVED_KEY) String journalEntryId,
            String payload
    ) {
        deadLetterPayloads.add(payload);
        log.error("Routed failed payment event to DLT key={} payload={}", journalEntryId, payload);
    }

    public List<String> getProcessedPayloads() {
        return List.copyOf(processedPayloads);
    }

    public List<String> getDeadLetterPayloads() {
        return List.copyOf(deadLetterPayloads);
    }


}
