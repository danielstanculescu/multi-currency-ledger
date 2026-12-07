package ch.daniel.ledger.web;

import ch.daniel.ledger.domain.Account;
import ch.daniel.ledger.service.PaymentService;
import ch.daniel.ledger.web.dto.AccountDtos.AccountResponse;
import ch.daniel.ledger.web.dto.AccountDtos.CreateAccountRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/accounts")
public class AccountController {

    private final PaymentService paymentService;
    private final SecurityContextHelper securityHelper;

    public AccountController(PaymentService paymentService, SecurityContextHelper securityHelper) {
        this.paymentService = paymentService;
        this.securityHelper = securityHelper;
    }

    @PostMapping
    public ResponseEntity<AccountResponse> createAccount(
            @Valid @RequestBody CreateAccountRequest request
    ){
        Jwt jwt = securityHelper.currentJwt();
        String subject = (jwt != null) ? jwt.getSubject() : "SYSTEM";

        Account created = paymentService.createAccount(
                subject,
                request.ownerName(),
                request.currency(),
                request.initialBalance()
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(AccountResponse.from(created));
    }

    @GetMapping
    public List<AccountResponse> listAccounts(
    ) {
        Jwt jwt = securityHelper.currentJwt();
        if (jwt == null) {
            return paymentService.getAccountsForUser("SYSTEM", true).stream()
                    .map(AccountResponse::from)
                    .toList();
        }
        return paymentService.getAccountsForUser(jwt.getSubject(), securityHelper.isAdmin()).stream()
                .map(AccountResponse::from)
                .toList();
    }

    @GetMapping("/{id}")
    public AccountResponse getAccount(@PathVariable UUID id) {
        Account account = paymentService.getAccount(id);
        Jwt jwt = securityHelper.currentJwt();

        if(jwt != null && !securityHelper.isAdmin() && !account.getOwnerSubject().equals(jwt.getSubject())) {
            throw new AccessDeniedException("You do not have permission to view this account");
        }
        return AccountResponse.from(account);
    }
}
