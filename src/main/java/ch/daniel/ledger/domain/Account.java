package ch.daniel.ledger.domain;

import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "accounts")
public class Account {

    @Id
    private UUID id;

    @Column(name = "owner_subject", nullable = false, length = 128)
    private String ownerSubject;

    @Column(name = "owner_name", nullable = false, length = 120)
    private String ownerName;

    @Column(name = "currency", nullable = false, length = 3)
    private String currency;

    @Column(name = "balance", nullable = false, precision = 19, scale = 4)
    private BigDecimal balance;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    @Column(name = "created_at", nullable = false, updatable = true)
    private Instant createdAt;

    protected Account() {}

    public Account(String ownerName, String currency, BigDecimal initialBalance) {
        this("SYSTEM", ownerName, currency, initialBalance);
    }

    public Account(String ownerSubject, String ownerName, String currency, BigDecimal initialBalance) {
        if (ownerSubject == null ||ownerSubject.isBlank()) {
            throw new IllegalArgumentException("ownerSubject must not be null or blank");
        }
        if (ownerName == null ||ownerName.isBlank()) {
            throw new IllegalArgumentException("ownerName must not be null or blank");
        }
        if (currency == null || currency.length() != 3) {
            throw  new IllegalArgumentException("currency must be a 3-letter ISO code");
        }
        if (initialBalance == null || initialBalance.compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException("initialBalance must be non-negative");
        }
        this.id = UUID.randomUUID();
        this.ownerSubject = ownerSubject;
        this.ownerName = ownerName;
        this.currency =  currency.toUpperCase();
        this.balance = initialBalance;
        this.createdAt = Instant.now();
    }

    public void debit(BigDecimal amount) {
        validatePositiveAmount(amount);
        if(this.balance.compareTo(amount) < 0) {
            throw new IllegalStateException("Insufficient funds in account " + id);
        }
        this.balance = this.balance.subtract(amount);
    }

    public void credit(BigDecimal amount) {
        validatePositiveAmount(amount);
        this.balance = this.balance.add(amount);
    }

    private void validatePositiveAmount(BigDecimal amount) {
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Amount must be strictly positive");
        }
    }

    public UUID getId() { return id; }
    public String getOwnerSubject() { return ownerSubject; }
    public String getOwnerName() { return ownerName; }
    public String getCurrency() { return currency; }
    public BigDecimal getBalance() { return balance; }
    public Long getVersion() { return version; }
    public Instant getCreatedAt() { return createdAt; }
}
