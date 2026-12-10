package ch.daniel.ledger.domain;

import java.math.BigDecimal;
import java.util.UUID;

public sealed interface  SettlementOutcome permits
    SettlementOutcome.Settled,
    SettlementOutcome.Replayed,
    SettlementOutcome.Rejected {

    record Settled(
            UUID journalEntryId,
            BigDecimal debitedAmount,
            BigDecimal creditedAmount
    ) implements SettlementOutcome {}

    record Replayed(
            UUID journalEntryId
    ) implements SettlementOutcome {}

    record Rejected(
            String reason
    ) implements SettlementOutcome {}
}

