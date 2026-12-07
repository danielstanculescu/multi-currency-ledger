package ch.daniel.ledger.web;

import ch.daniel.ledger.domain.Account;
import ch.daniel.ledger.service.PaymentService;
import ch.daniel.ledger.web.dto.PaymentDtos.PaymentRequest;
import ch.daniel.ledger.web.dto.PaymentDtos.PaymentResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/payments")
public class PaymentController {

    private final PaymentService paymentService;
    private final SecurityContextHelper securityHelper;

    public PaymentController(PaymentService paymentService, SecurityContextHelper securityHelper) {
        this.paymentService = paymentService;
        this.securityHelper = securityHelper;
    }

    @PostMapping
    public ResponseEntity<PaymentResponse> createPayment(
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody PaymentRequest request
    ) {
        Jwt jwt = securityHelper.currentJwt();
        if (jwt != null && !securityHelper.isAdmin()) {
            Account sourceAccount = paymentService.getAccount(request.fromAccountId());
            if (!sourceAccount.getOwnerSubject().equals(jwt.getSubject())) {
                throw new AccessDeniedException("You can only initiate transfers from your own accounts");
            }
        }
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
}
