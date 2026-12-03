package ch.daniel.ledger.service;

import ch.daniel.ledger.domain.Account;
import ch.daniel.ledger.domain.JournalEntry;
import ch.daniel.ledger.repository.AccountRepository;
import ch.daniel.ledger.repository.JournalEntryRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.UUID;

@Service
public class PaymentService {

    private static final int MAX_OPTIMISTIC_RETRIES = 3;
    private static final Duration LOCK_TTL = Duration.ofSeconds(10);

    private final AccountRepository accountRepository;
    private final JournalEntryRepository journalEntryRepository;
    private final LedgerTransactionExecutor transactionExecutor;
    private final StringRedisTemplate redisTemplate;

    public PaymentService(
            AccountRepository accountRepository,
            JournalEntryRepository journalEntryRepository,
            LedgerTransactionExecutor transactionExecutor,
            StringRedisTemplate redisTemplate
    ) {
        this.accountRepository = accountRepository;
        this.journalEntryRepository = journalEntryRepository;
        this.transactionExecutor = transactionExecutor;
        this.redisTemplate = redisTemplate;
    }

    @Transactional
    public Account createAccount(String ownerName, String currency, BigDecimal initialBalance) {
        return accountRepository.save(new Account(ownerName, currency, initialBalance));
    }

    @Transactional(readOnly = true)
    public Account getAccount(UUID accountId) {
        return accountRepository.findById(accountId)
                .orElseThrow(() -> new IllegalArgumentException("Account not found: " + accountId));
    }

    public TransferResult transfer(
            String idempotencyKey,
            UUID fromAccountId,
            UUID toAccountId,
            BigDecimal amount,
            String description
    ) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new IllegalArgumentException("Idempotency-Key header is required");
        }

        var existing = journalEntryRepository.findByIdempotencyKey(idempotencyKey);
        if (existing.isPresent()) {
            return new TransferResult(existing.get().getId(), true);
        }

        String lockKey = "idem:lock:" + idempotencyKey;
        Boolean acquired = redisTemplate.opsForValue().setIfAbsent(lockKey, "PROCESSING", LOCK_TTL);
        if (Boolean.FALSE.equals(acquired)) {
            throw new IllegalStateException("Duplicate request currently in progress for key: " + idempotencyKey);
        }

        try {
            for (int attempt = 1; attempt <= MAX_OPTIMISTIC_RETRIES; attempt++) {
                try {
                    System.out.println("test1");
                    JournalEntry entry = transactionExecutor.executeTransfer(idempotencyKey, fromAccountId, toAccountId, amount, description);
                    System.out.println("test2");
                    return new TransferResult(entry.getId(), false);
                } catch (ObjectOptimisticLockingFailureException ex) {
                    if (attempt == MAX_OPTIMISTIC_RETRIES) {
                        throw new IllegalStateException("Concurrent modification conflict after " + MAX_OPTIMISTIC_RETRIES + " retries", ex);
                    }
                } catch (DataIntegrityViolationException ex) {
                    /*
                    Fallback
                     */
                    return journalEntryRepository.findByIdempotencyKey(idempotencyKey)
                            .map(entry -> new TransferResult(entry.getId(), true))
                            .orElseThrow(() -> ex);
                }
            }
            throw new IllegalStateException("Unreachable");
        } finally {
            redisTemplate.delete(lockKey);
        }
    }

    public record TransferResult(UUID journalEntryId, boolean replayed) {}
}
