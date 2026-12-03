package ch.daniel.ledger.web;

import ch.daniel.ledger.domain.Account;
import ch.daniel.ledger.service.PaymentService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
public class PaymentController {

    private final PaymentService paymentService;

    public PaymentController(PaymentService paymentService) {
        this.paymentService = paymentService;
    }

    @PostMapping("/accounts")
    public ResponseEntity<AccountResponse> createAccount(@Valid @RequestBody CreateAccountRequest request){
        Account created = paymentService.createAccount(
                request.ownerName(),
                request.currency(),
                request.initialBalance()
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(AccountResponse.from(created));
    }

    @GetMapping("/accounts/{id}")
    public AccountResponse getAccount(@PathVariable UUID id) {
        return AccountResponse.from(paymentService.getAccount(id));
    }

    @PostMapping("/payments")
    public ResponseEntity<PaymentResponse> createPayment(
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody PaymentRequest request
    ) {
        PaymentService.TransferResult result = paymentService.transfer(
                idempotencyKey,
                request.fromAccountId(),
                request.toAccountId(),
                request.amount(),
                request.description()
        );

        HttpStatus status = result.replayed() ? HttpStatus.OK : HttpStatus.CREATED;
        return ResponseEntity.status(status).body(new PaymentResponse(
                result.journalEntryId(),
                idempotencyKey,
                result.replayed() ? "REPLAYED" : "SETTLED"
        ));
    }

    public record CreateAccountRequest(
            @NotBlank String ownerName,
            @NotBlank @Size(min = 3, max = 3) String currency,
            @NotNull @DecimalMin("0.00") BigDecimal initialBalance
    ) {}

    public record AccountResponse(
            UUID id,
            String ownerName,
            String currency,
            BigDecimal balance,
            Long version
    ) {
        static AccountResponse from(Account a) {
            return new AccountResponse(a.getId(), a.getOwnerName(), a.getCurrency(), a.getBalance(), a.getVersion());
        }
    }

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
