package ch.daniel.ledger.web.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.util.UUID;

public final class PaymentDtos {

    private PaymentDtos() {}

    public record PaymentRequest(
            @NotNull UUID fromAccountId,
            @NotNull UUID toAccountId,
            @NotNull @DecimalMin("0.0001") BigDecimal amount,
            @NotBlank String description
    ) {}

    public record PaymentResponse(
            UUID journalEntryId,
            String idempotencyKey,
            String status
    ) {}
}
