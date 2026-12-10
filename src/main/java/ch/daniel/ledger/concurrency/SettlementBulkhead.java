package ch.daniel.ledger.concurrency;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

@Component
public class SettlementBulkhead {

    private final Semaphore permits;
    private final long acquireTimeoutMs;

    public SettlementBulkhead(
            @Value("${ledger.concurrency.max-concurrent-settlements:32}") int maxPermits,
            @Value("${ledger.concurrency.acquire-timeout-ms:500}") long acquireTimeoutMs
    ) {
        // fair queue prevents thread starvation
        this.permits = new Semaphore(maxPermits, true);
        this.acquireTimeoutMs = acquireTimeoutMs;
    }

    public <T> T execute(Supplier<T> task) {
        boolean acquired = false;
        try {
            acquired = permits.tryAcquire(acquireTimeoutMs, TimeUnit.MILLISECONDS);
            if (!acquired) {
                throw new IllegalStateException("Settlement bulkhead saturated — please retry shortly");
            }
            return task.get();
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Settlement interrupted while waiting for bulkhead permit", ie);
        } finally {
            if (acquired) {
                permits.release();
            }
        }
    }

}
