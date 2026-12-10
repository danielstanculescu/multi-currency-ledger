package ch.daniel.ledger.service;

/*
    ! Helper transactional bean so Spring's @Transactional proxy intercepts retries cleanly
    (separate the retry loop PaymentService from the @Transactional unit of work (this class)
 */

import ch.daniel.ledger.domain.*;
import ch.daniel.ledger.repository.AccountRepository;
import ch.daniel.ledger.repository.JournalEntryRepository;
import ch.daniel.ledger.repository.OutboxEventRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.UUID;

@Component
public class LedgerTransactionExecutor {

    private static final String FX_CLEARING_PREFIX = "FX_CLEARING";
    private static final int FX_CLEARING_SHARDS = 16;
    private static final BigDecimal INITIAL_FX_LIQUIDITY = new BigDecimal("10000000.0000");

    private final AccountRepository accountRepository;
    private final JournalEntryRepository journalEntryRepository;
    private final OutboxEventRepository outboxEventRepository;
    private final FxRateService fxRateService;

    public LedgerTransactionExecutor(
            AccountRepository accountRepository,
            JournalEntryRepository journalEntryRepository,
            OutboxEventRepository outboxEventRepository,
            FxRateService fxRateService
    ) {
        this.accountRepository = accountRepository;
        this.journalEntryRepository = journalEntryRepository;
        this.outboxEventRepository = outboxEventRepository;
        this.fxRateService = fxRateService;
    }

    @Transactional
    public SettlementOutcome executeTransfer(
            String idempotencyKey,
            String requestHash,
            UUID fromAccountId,
            UUID toAccountId,
            BigDecimal amount,
            String description
    ) {

        var existing = journalEntryRepository.findByIdempotencyKey(idempotencyKey);
        if (existing.isPresent()) {
            JournalEntry entry = existing.get();
            if (!entry.getRequestHash().equals(requestHash)) {
                throw new IdempotencyConflictException("Idempotency-Key '" + idempotencyKey + "' was already used with different request parameters");
            }
            return new SettlementOutcome.Replayed(entry.getId());
        }

        if(fromAccountId.equals(toAccountId)) {
            throw new IllegalArgumentException("Source and destination accounts must be distinct");
        }

        Account sender = accountRepository.findById(fromAccountId)
                .orElseThrow(() -> new IllegalArgumentException("Source account not found: " + fromAccountId));
        Account receiver = accountRepository.findById(toAccountId)
                .orElseThrow(() -> new IllegalArgumentException("Destination account not found: " + toAccountId));

        if (sender.getBalance().compareTo(amount) < 0) {
            return new SettlementOutcome.Rejected("Insufficient funds on account " + fromAccountId);
        }

        JournalEntry entry = new JournalEntry(idempotencyKey, requestHash, description);

        BigDecimal creditedAmount;
        if (sender.getCurrency().equals(receiver.getCurrency())) {
            sender.debit(amount);
            receiver.credit(amount);

            entry.addPosting(sender, PostingDirection.DEBIT, amount);
            entry.addPosting(receiver, PostingDirection.CREDIT, amount);
            creditedAmount = amount;
        }
        else {
            creditedAmount = fxRateService.convert(amount, sender.getCurrency(), receiver.getCurrency());
            Account sourceFXClearing = getOrCreateFxClearingAccount(sender.getCurrency());
            Account targetFXClearing = getOrCreateFxClearingAccount(receiver.getCurrency());

            sender.debit(amount);
            sourceFXClearing.credit(amount);
            entry.addPosting(sender, PostingDirection.DEBIT, amount);
            entry.addPosting(sourceFXClearing, PostingDirection.CREDIT, amount);

            targetFXClearing.debit(creditedAmount);
            receiver.credit(creditedAmount);
            entry.addPosting(targetFXClearing, PostingDirection.DEBIT, creditedAmount);
            entry.addPosting(receiver, PostingDirection.CREDIT, creditedAmount);
        }

        entry.validateBalanced();
        JournalEntry savedEntry = journalEntryRepository.save(entry);

        String payload = """
                {"journalEntryId":"%s","idempotencyKey":"%s","fromAccountId":"%s","toAccountId":"%s","debitedAmount":"%s","sourceCurrency":"%s","creditedAmount":"%s","targetCurrency":"%s"}
                """.formatted(
                savedEntry.getId(),
                idempotencyKey,
                sender.getId(),
                receiver.getId(),
                amount.toPlainString(),
                sender.getCurrency(),
                creditedAmount.toPlainString(),
                receiver.getCurrency()
        ).trim();

        outboxEventRepository.save(new OutboxEvent(
                "JournalEntry",
                savedEntry.getId().toString(),
                "PAYMENT_SETTLED",
                payload
        ));

        return new SettlementOutcome.Settled(savedEntry.getId(), amount, creditedAmount);
    }

    private Account getOrCreateFxClearingAccount(String currency) {
        int shard = java.util.concurrent.ThreadLocalRandom.current().nextInt(FX_CLEARING_SHARDS);
        String ownerName = FX_CLEARING_PREFIX + currency + "_" + shard;
        return accountRepository.findByOwnerNameAndCurrency(ownerName, currency)
                .orElseGet(() -> {
                    try {
                        return accountRepository.saveAndFlush(
                                new Account(ownerName, currency, INITIAL_FX_LIQUIDITY)
                        );
                    } catch (DataIntegrityViolationException e) {
                        return accountRepository.findByOwnerNameAndCurrency(ownerName, currency)
                                .orElseThrow();
                    }
                });
    }


}
