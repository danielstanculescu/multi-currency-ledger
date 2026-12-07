package ch.daniel.ledger.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "fx_rates")
public class FxRate {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "currency_pair", nullable = false, length = 7)
    private String currencyPair;

    @Column(name = "mid_rate", nullable = false, precision = 19, scale = 6)
    private BigDecimal midRate;

    @Column(name = "spread_bps", nullable = false)
    private int spreadBps;

    @Column(name = "effective_rate", nullable = false, precision = 19, scale = 6)
    private BigDecimal effectiveRate;

    @Column(name = "updated_by", nullable = false, length = 128)
    private String updatedBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected FxRate() {}

    public FxRate(String currencyPair, BigDecimal midRate, int spreadBps, String updatedBy) {
        if (currencyPair == null || !currencyPair.matches("^[A-Z]{3}_[A-Z]{3}$")) {
            throw new IllegalArgumentException("Invalid currency pair format (expected e.g. CHF_EUR)");
        }
        if (midRate == null || midRate.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("midRate must be positive");
        }
        if (spreadBps < 0 || spreadBps > 5000) {
            throw new IllegalArgumentException("spreadBps must be between 0 and 5000");
        }
        this.id = UUID.randomUUID();
        this.currencyPair = currencyPair;
        this.midRate = midRate.setScale(6, RoundingMode.HALF_EVEN);
        this.spreadBps = spreadBps;

        // effectiveRate = midRate * (1 - spreadBps / 10_000)
        BigDecimal spreadMultiplier = BigDecimal.ONE.subtract(
                BigDecimal.valueOf(spreadBps).divide(BigDecimal.valueOf(10_000), 6, RoundingMode.HALF_EVEN)
        );
        this.effectiveRate = this.midRate.multiply(spreadMultiplier).setScale(6, RoundingMode.HALF_EVEN);
        this.updatedBy = (updatedBy == null || updatedBy.isBlank()) ? "SYSTEM" : updatedBy;
        this.createdAt = Instant.now();
    }

    public UUID getId() { return id; }
    public String getCurrencyPair() { return currencyPair; }
    public BigDecimal getMidRate() { return midRate; }
    public int getSpreadBps() { return spreadBps; }
    public BigDecimal getEffectiveRate() { return effectiveRate; }
    public String getUpdatedBy() { return updatedBy; }
    public Instant getCreatedAt() { return createdAt; }
}
