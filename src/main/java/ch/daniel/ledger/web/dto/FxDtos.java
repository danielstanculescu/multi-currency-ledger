package ch.daniel.ledger.web.dto;

import ch.daniel.ledger.domain.FxRate;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public final class FxDtos {

    private FxDtos() {}

    public record UpdateFxRateRequest(
            @NotBlank String currencyPair,
            @NotNull @DecimalMin("0.0001") BigDecimal midRate,
            int spreadBps
    ) {}

    public record FxRateResponse(
            UUID id,
            String currencyPair,
            BigDecimal midRate,
            int spreadBps,
            BigDecimal effectiveRate,
            String updatedBy,
            Instant createdAt
    ) {
        public static FxRateResponse from(FxRate r) {
            return new FxRateResponse(
                    r.getId(),
                    r.getCurrencyPair(),
                    r.getMidRate(),
                    r.getSpreadBps(),
                    r.getEffectiveRate(),
                    r.getUpdatedBy(),
                    r.getCreatedAt()
            );
        }
    }

    public record FxQuoteResponse(
            String fromCurrency,
            String toCurrency,
            BigDecimal rate,
            BigDecimal sourceAmount,
            BigDecimal convertedAmount
    ) {}
}
