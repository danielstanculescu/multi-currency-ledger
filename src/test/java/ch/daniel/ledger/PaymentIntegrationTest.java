package ch.daniel.ledger;

import ch.daniel.ledger.messaging.OutboxPublisher;
import ch.daniel.ledger.messaging.PaymentAuditConsumer;
import ch.daniel.ledger.repository.AccountRepository;
import ch.daniel.ledger.web.PaymentController.AccountResponse;
import ch.daniel.ledger.web.PaymentController.CreateAccountRequest;
import ch.daniel.ledger.web.PaymentController.PaymentRequest;
import ch.daniel.ledger.web.PaymentController.PaymentResponse;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.*;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.springframework.test.web.servlet.client.assertj.RestTestClientResponse;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests these critical distributed-systems guarantees:
 *  - Cross-Currency Settlement & Kafka Outbox Delivery
 *      - Verifies CHF -> EUR conversion
 *      - Balanced postings
 *      - Asynchronous arrival in PaymentAuditConsumer
 *  - Idempotent Replay vs. Payload Mismatch (422 Unprocessable Content)
 *      - Verifies identical retries return 200 OK without double-debiting
 *      - Modifying an amount on the same Idempotency-Key return 422
 *  - Concurrent Double-Spend Race Condition (ExecutorService + CountDownLatch)
 *      - 10 simultaneous threads trying to withdraw 100.00 each from an account holding only 300.00
 *      and providing optimistic locking (@Version) allows at most 3 to succeed and never drives the balance negative
 *  - Kafka Dead-Letter Queue (.DLT) Routing
 *      - Publishes a poison-pill event and verifies it routes to PaymentAuditConsumer.getDeadLetterPayloads() after retries
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Testcontainers
class PaymentIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");

    @Container
    @ServiceConnection
    @SuppressWarnings("resource")
    static GenericContainer<?> redis = new GenericContainer<>(DockerImageName.parse("redis:7-alpine"))
            .withExposedPorts(6379);

    @Container
    @ServiceConnection
    static KafkaContainer kafka = new KafkaContainer(DockerImageName.parse("apache/kafka:3.8.0"));

    @Autowired
    private AccountRepository accountRepository;

    @Autowired
    private PaymentAuditConsumer auditConsumer;

    @Autowired
    private KafkaTemplate<String, String> kafkaTemplate;

    @LocalServerPort
    private int port;

    private RestTestClient restTestClient;

    @BeforeEach
    void setUp() {
        this.restTestClient = RestTestClient.bindToServer()
                .baseUrl("http://localhost:" + port)
                .build();
    }

    @Test
    @DisplayName("Should settle cross-currency transfer, enforce idempotency fingerprinting, and publish to Kafka")
    void shouldSettleCrossCurrencyAndEnforceIdempotency() {
        AccountResponse aliceChf = createAccount("Alice", "CHF", new BigDecimal("1000.0000"));
        AccountResponse bobEur = createAccount("Bob", "EUR", new BigDecimal("500.0000"));

        String idempotencyKey = "idem-" + UUID.randomUUID();
        PaymentRequest request = new PaymentRequest(
                aliceChf.id(),
                bobEur.id(),
                new BigDecimal("100.0000"),
                "Cross-currency settlement"
        );

        // Initial
        PaymentResponse firstBody = sendPaymentExpectSuccess(idempotencyKey, request, 201);
        assertThat(firstBody).isNotNull();
        assertThat(firstBody.status()).isEqualTo("SETTLED");

        // Reply
        PaymentResponse replayBody = sendPaymentExpectSuccess(idempotencyKey, request, 200);
        assertThat(replayBody).isNotNull();
        assertThat(replayBody.status()).isEqualTo("REPLAYED");
        assertThat(replayBody.journalEntryId()).isEqualTo(firstBody.journalEntryId());

        // Same idempotency-key, just change the amount
        PaymentRequest tamperedRequest = new PaymentRequest(
                aliceChf.id(),
                bobEur.id(),
                new BigDecimal("250.0000"),
                "Tampered amount"
        );

        RestTestClient.ResponseSpec spec = sendPaymentSpec(idempotencyKey, tamperedRequest);
        RestTestClientResponse response = RestTestClientResponse.from(spec);
        assertThat(response).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);

        // check balances
        assertThat(accountRepository.findById(aliceChf.id()).orElseThrow().getBalance())
                .isEqualByComparingTo("900.0000");
        assertThat(accountRepository.findById(bobEur.id()).orElseThrow().getBalance())
                .isEqualByComparingTo("608.7200");


        // check OutboxPublisher delivered event to Kafka consumer asynchronously
        String expectedJournalId = firstBody.journalEntryId().toString();
        Awaitility.await()
                .atMost(Duration.ofSeconds(10))
                .untilAsserted(() -> assertThat(auditConsumer.getProcessedPayloads())
                        .anyMatch(payload -> payload.contains(expectedJournalId)));
    }

    @Test
    @DisplayName("Should prevent double-spend overdrafts under 10 concurrent threads via @Version optimistic locking")
    void shouldPreventOverdraftUnderHighConcurrency() throws InterruptedException {
        AccountResponse source = createAccount("ConcurrentSender", "CHF", new BigDecimal("300.0000"));
        AccountResponse target = createAccount("ConcurrentReceiver", "CHF", new BigDecimal("0.0000"));

        int threadCount = 10;
        try (ExecutorService executor = Executors.newFixedThreadPool(threadCount)) {
            CountDownLatch readyLatch = new CountDownLatch(threadCount);
            CountDownLatch startLatch = new CountDownLatch(1);
            AtomicInteger successCount = new AtomicInteger(0);

            List<Future<?>> futures = new ArrayList<>();
            for (int i = 0; i < threadCount; i++) {
                final String key = "concurrent-" + UUID.randomUUID();
                futures.add(executor.submit(() -> {
                    readyLatch.countDown();
                    try{
                        startLatch.await();
                        PaymentRequest req = new PaymentRequest(
                                source.id(), target.id(), new BigDecimal("100.0000"), "Race test"
                        );

                        HttpStatusCode statusCode = sendPaymentAndGetStatusCode(key, req);
                        if (statusCode == HttpStatus.CREATED) {
                            successCount.incrementAndGet();
                        }
                    } catch (Exception ignored) {
                    }
                }));
            }

            readyLatch.await();
            startLatch.countDown();
            for (Future<?> f : futures) {
                try {
                    f.get(15, TimeUnit.SECONDS);
                } catch (Exception ignored) {}
            }
            executor.shutdown();

            BigDecimal finalSourceBalance = accountRepository.findById(source.id()).orElseThrow().getBalance();
            BigDecimal finalTargetBalance = accountRepository.findById(target.id()).orElseThrow().getBalance();

            assertThat(successCount.get()).isLessThanOrEqualTo(3).isGreaterThanOrEqualTo(1);
            assertThat(finalSourceBalance).isGreaterThanOrEqualTo(BigDecimal.ZERO);
            assertThat(finalSourceBalance.add(finalTargetBalance)).isEqualByComparingTo("300.0000");
        }
    }

    @Test
    @DisplayName("Should route poison-pill events to Kafka Dead-Letter Topic after retries")
    void shouldRoutePoisonPillToDeadLetterTopic() {
        String poisonKey = "poison-" + UUID.randomUUID();
        String poisonPayload = "{\"journalEntryId\":\"" + poisonKey + "\",\"simulatePoisonPill\":true}";

        kafkaTemplate.send(OutboxPublisher.PAYMENT_EVENTS_TOPIC, poisonKey, poisonPayload);

        Awaitility.await()
                .atMost(Duration.ofSeconds(15))
                .untilAsserted(() -> assertThat(auditConsumer.getDeadLetterPayloads())
                        .anyMatch(payload -> payload.contains(poisonKey)));
    }

    private AccountResponse createAccount(String owner, String currency, BigDecimal balance) {
        CreateAccountRequest req = new CreateAccountRequest(owner, currency, balance);
        return restTestClient.post()
                .uri("/api/v1/accounts")
                .contentType(MediaType.APPLICATION_JSON)
                .body(req)
                .exchange()
                .expectStatus().isCreated()
                .expectBody(AccountResponse.class)
                .returnResult()
                .getResponseBody();
    }

    private RestTestClient.ResponseSpec sendPaymentSpec (
            String idempotencyKey,
            PaymentRequest body
    ) {
        return restTestClient.post()
                .uri("/api/v1/payments")
                .contentType(MediaType.APPLICATION_JSON)
                .header("Idempotency-Key", idempotencyKey)
                .body(body)
                .exchange();
    }

    private PaymentResponse sendPaymentExpectSuccess(
            String idempotencyKey,
            PaymentRequest body,
            int expectedStatusCode
    ) {
        return sendPaymentSpec(idempotencyKey, body)
                .expectStatus()
                .isEqualTo(expectedStatusCode)
                .expectBody(PaymentResponse.class)
                .returnResult()
                .getResponseBody();
    }

    private HttpStatusCode sendPaymentAndGetStatusCode (
            String idempotencyKey,
            PaymentRequest body
    ) {
        return sendPaymentSpec(idempotencyKey, body)
                .expectBody(Void.class)
                .returnResult()
                .getStatus();
    }
}
