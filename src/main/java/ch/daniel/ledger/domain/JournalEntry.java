package ch.daniel.ledger.domain;

import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import java.util.stream.Collectors;

@Entity
@Table(name = "journal_entries")
public class JournalEntry {

    @Id
    private UUID id;

    @Column(name = "idempotency_key", nullable = false, unique = true, length = 128)
    private String idempotencyKey;

    @Column(name = "request_hash", nullable = false, length = 64)
    private String requestHash;

    @Column(name = "description", nullable = false)
    private String description;

    @Column(name= "created_at", nullable = false, updatable = true)
    private Instant createdAt;

    @OneToMany(mappedBy = "journalEntry", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<LedgerPosting> postings = new ArrayList<>();


    protected JournalEntry() { }

    public JournalEntry(String idempotencyKey, String requestHash, String description) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new IllegalArgumentException("idempotencyKey must not be null or blank");
        }
        if (requestHash == null || requestHash.isBlank()) {
            throw  new IllegalArgumentException("requestHash must not be null or blank");
        }
        if (description == null || description.isBlank()) {
            throw new IllegalArgumentException("description must not be null or blank");
        }
        this.id = UUID.randomUUID();
        this.idempotencyKey = idempotencyKey;
        this.requestHash = requestHash;
        this.description = description;
        this.createdAt = Instant.now();
    }

    public void addPosting(Account account, PostingDirection direction, BigDecimal amount) {
        LedgerPosting posting = new LedgerPosting(this, account, direction, amount);
        this.postings.add(posting);
    }

    public void validateBalanced() {
        if (postings.size() < 2) {
            throw new IllegalStateException("A journal entry must contain at least 2 postings");
        }

        Map<String, BigDecimal> netByCurrency = postings.stream()
                .collect(Collectors.groupingBy(
                        LedgerPosting::getCurrency,
                        Collectors.reducing(
                                BigDecimal.ZERO,
                                p -> p.getDirection() == PostingDirection.CREDIT ? p.getAmount() : p.getAmount().negate(),
                                BigDecimal::add
                        )
                ));

        for (Map.Entry<String, BigDecimal> entry : netByCurrency.entrySet()) {
            if (entry.getValue().compareTo(BigDecimal.ZERO) != 0) {
               throw new IllegalStateException("Unbalanced journal entry for currency " + entry.getKey() + ": net diff = " + entry.getValue());
            }
        }
    }

    public UUID getId() { return id; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public String getRequestHash() { return  requestHash; }
    public String getDescription() { return description; }
    public Instant getCreatedAt() { return createdAt; }
    public List<LedgerPosting> getPostings() { return Collections.unmodifiableList(postings); }
}
