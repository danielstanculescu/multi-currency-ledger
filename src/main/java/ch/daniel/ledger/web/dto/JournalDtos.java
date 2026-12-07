package ch.daniel.ledger.web.dto;

import ch.daniel.ledger.domain.JournalEntry;
import ch.daniel.ledger.domain.LedgerPosting;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class JournalDtos {

    private JournalDtos() {}

    public record JournalEntryResponse(
            UUID id,
            String idempotencyKey,
            String description,
            Instant createdAt,
            List<PostingResponse> postings
    ) {
        public static JournalEntryResponse from(JournalEntry entry) {
            return new JournalEntryResponse(
                    entry.getId(),
                    entry.getIdempotencyKey(),
                    entry.getDescription(),
                    entry.getCreatedAt(),
                    entry.getPostings().stream().map(PostingResponse::from).toList()
            );
        }
    }

    public record PostingResponse(
            UUID id,
            UUID accountId,
            String direction,
            BigDecimal amount,
            String currency
    ) {
        public static PostingResponse from(LedgerPosting p) {
            return new PostingResponse(
                    p.getId(),
                    p.getAccount().getId(),
                    p.getDirection().name(),
                    p.getAmount(),
                    p.getCurrency()
            );
        }
    }
}
