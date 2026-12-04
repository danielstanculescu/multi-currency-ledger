package ch.daniel.ledger.service;

import ch.daniel.ledger.domain.Account;
import ch.daniel.ledger.domain.JournalEntry;
import ch.daniel.ledger.repository.AccountRepository;
import ch.daniel.ledger.repository.JournalEntryRepository;
import org.apache.logging.log4j.message.Message;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

@Service
public class PaymentService {

    private static final int MAX_OPTIMISTIC_RETRIES = 8;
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
    public Account createAccount(String ownerSubject, String ownerName, String currency, BigDecimal initialBalance) {
        return accountRepository.save(new Account(ownerSubject, ownerName, currency, initialBalance));
    }

    @Transactional(readOnly = true)
    public Account getAccount(UUID accountId) {
        return accountRepository.findById(accountId)
                .orElseThrow(() -> new IllegalArgumentException("Account not found: " + accountId));
    }

    @Transactional(readOnly = true)
    public List<Account> getAccountsForUser(String ownerSubject, boolean isAdmin) {
        if (isAdmin) {
            return accountRepository.findAll();
        }
        return accountRepository.findByOwnerSubject(ownerSubject);
    }

    @Transactional(readOnly = true)
    public List<JournalEntry> getAllJournalEntries() {
        return journalEntryRepository.findAllByOrderByCreatedAtDesc();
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

        String requestHash = computeRequestHash(fromAccountId, toAccountId, amount);

        var existing = journalEntryRepository.findByIdempotencyKey(idempotencyKey);
        if (existing.isPresent()) {
            JournalEntry entry = existing.get();
            if(!entry.getRequestHash().equals(requestHash)){
                throw new IdempotencyConflictException("Idempotency-Key '" + idempotencyKey + "' was already used with different request parameters");
            }

            return new TransferResult(entry.getId(), true);
        }

        String lockKey = "idem:lock:" + idempotencyKey;
        Boolean acquired = redisTemplate.opsForValue().setIfAbsent(lockKey, "PROCESSING", LOCK_TTL);
        if (Boolean.FALSE.equals(acquired)) {
            throw new IllegalStateException("Duplicate request currently in progress for key: " + idempotencyKey);
        }

        try {
            for (int attempt = 1; attempt <= MAX_OPTIMISTIC_RETRIES; attempt++) {
                try {
                    JournalEntry entry = transactionExecutor.executeTransfer(idempotencyKey, requestHash, fromAccountId, toAccountId, amount, description);
                    return new TransferResult(entry.getId(), false);
                } catch (ObjectOptimisticLockingFailureException ex) {
                    if (attempt == MAX_OPTIMISTIC_RETRIES) {
                        throw new IllegalStateException("Concurrent modification conflict after " + MAX_OPTIMISTIC_RETRIES + " retries", ex);
                    }
                    try {
                        Thread.sleep(java.util.concurrent.ThreadLocalRandom.current().nextInt(5, 25));
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        throw new IllegalStateException("Interrupted during optimistic lock retry", ie);
                    }
                } catch (DataIntegrityViolationException ex) {
                    /*
                    Fallback
                     */
                    JournalEntry existingEntry = journalEntryRepository.findByIdempotencyKey(idempotencyKey)
                            .orElseThrow(() -> ex);

                    if(!existingEntry.getRequestHash().equals(requestHash)) {
                        throw new IdempotencyConflictException("Idempotency-Key '" + idempotencyKey + "' was already used with different request parameters");
                    }
                    return new TransferResult(existingEntry.getId(), true);
                }
            }
            throw new IllegalStateException("Unreachable");
        } finally {
            redisTemplate.delete(lockKey);
        }
    }

    private String computeRequestHash(UUID fromAccountId, UUID toAccountId, BigDecimal amount) {
        String canonical = fromAccountId + ":" + toAccountId + ":" + amount.stripTrailingZeros().toPlainString();
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hashBytes = digest.digest(canonical.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hashBytes);
        } catch(NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 algorithm unavailable", e);
        }
    }

    public record TransferResult(UUID journalEntryId, boolean replayed) {}
}
