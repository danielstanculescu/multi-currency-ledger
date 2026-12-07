package ch.daniel.ledger.web.dto;

import ch.daniel.ledger.domain.Account;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.UUID;

public final class AccountDtos {

    private AccountDtos() {}

    public record CreateAccountRequest(
            @NotBlank String ownerName,
            @NotBlank @Size(min = 3, max = 3) String currency,
            @NotNull @DecimalMin("0.00") BigDecimal initialBalance
    ) {}

    public record AccountResponse(
            UUID id,
            String ownerSubject,
            String ownerName,
            String currency,
            BigDecimal balance,
            Long version
    ) {
        public static AccountResponse from(Account account) {
            return new AccountResponse(
                    account.getId(),
                    account.getOwnerSubject(),
                    account.getOwnerName(),
                    account.getCurrency(),
                    account.getBalance(),
                    account.getVersion()
            );
        }
    }
}