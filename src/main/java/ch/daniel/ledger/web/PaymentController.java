package ch.daniel.ledger.web;

import ch.daniel.ledger.domain.Account;
import ch.daniel.ledger.domain.JournalEntry;
import ch.daniel.ledger.domain.LedgerPosting;
import ch.daniel.ledger.service.FxRateService;
import ch.daniel.ledger.service.PaymentService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
public class PaymentController {

    private final PaymentService paymentService;
    private final FxRateService fxRateService;

    public PaymentController(PaymentService paymentService, FxRateService fxRateService) {
        this.paymentService = paymentService;
        this.fxRateService = fxRateService;
    }

    @PostMapping("/accounts")
    public ResponseEntity<AccountResponse> createAccount(
            @Valid @RequestBody CreateAccountRequest request
    ){
        Jwt jwt = currentJwt();
        String subject = (jwt != null) ? jwt.getSubject() : "SYSTEM";
        Account created = paymentService.createAccount(
                subject,
                request.ownerName(),
                request.currency(),
                request.initialBalance()
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(AccountResponse.from(created));
    }

    @GetMapping("/accounts")
    public List<AccountResponse> listAccounts(
            Authentication authentication
    ) {
        Jwt jwt = currentJwt();
        boolean isAdmin = hasAdminRole(authentication);
        String subject = (jwt != null) ? jwt.getSubject() : "SYSTEM";

        if (jwt == null) {
            return paymentService.getAccountsForUser("SYSTEM", true).stream()
                    .map(AccountResponse::from)
                    .toList();
        }
        return paymentService.getAccountsForUser(subject, isAdmin).stream()
                .map(AccountResponse::from)
                .toList();
    }

    @GetMapping("/accounts/{id}")
    public AccountResponse getAccount(
            @PathVariable UUID id,
            Authentication authentication
    ) {
        Jwt jwt = currentJwt();
        Account account = paymentService.getAccount(id);
        if(jwt != null && !hasAdminRole(authentication) && !account.getOwnerSubject().equals(jwt.getSubject())) {
            throw new AccessDeniedException("You do not have permission to view this account");
        }
        return AccountResponse.from(account);
    }

    @PostMapping("/payments")
    public ResponseEntity<PaymentResponse> createPayment(
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            Authentication authentication,
            @Valid @RequestBody PaymentRequest request
    ) {
        Jwt jwt = currentJwt();
        if (jwt != null && !hasAdminRole(authentication)) {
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

    @GetMapping("/journal-entries")
    public List<JournalEntryResponse> listAllOperations() {
        Jwt jwt = currentJwt();
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (jwt != null && !hasAdminRole(authentication)) {
            throw new AccessDeniedException("Admin role required to view global journal entries");
        }
        return paymentService.getAllJournalEntries().stream()
                .map(JournalEntryResponse::from)
                .toList();
    }

    @GetMapping("/fx/quote")
    public FxQuoteResponse getFxQuote(
            @RequestParam String from,
            @RequestParam String to,
            @RequestParam @DecimalMin("0.0001") BigDecimal amount
    ) {
        BigDecimal rate = fxRateService.getRate(from, to);
        BigDecimal convertedAmount = fxRateService.convert(amount, from, to);
        return new FxQuoteResponse(
                from.toUpperCase(),
                to.toUpperCase(),
                rate,
                amount,
                convertedAmount
        );
    }

    public record FxQuoteResponse(
            String fromCurrency,
            String toCurrency,
            BigDecimal rate,
            BigDecimal sourceAmount,
            BigDecimal convertedAmount
    ) {}

    private boolean hasAdminRole(Authentication authentication) {
        if (authentication == null) {
            return false;
        }
        return authentication.getAuthorities().stream()
                .anyMatch(auth -> "ROLE_ADMIN".equals(auth.getAuthority()));
    }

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
        static AccountResponse from(Account a) {
            return new AccountResponse(a.getId(), a.getOwnerSubject(), a.getOwnerName(), a.getCurrency(), a.getBalance(), a.getVersion());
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

    public record PostingResponse(
            UUID id,
            UUID accountId,
            String direction,
            BigDecimal amount,
            String currency
    ) {
        static PostingResponse from(LedgerPosting p) {
            return new PostingResponse(
                    p.getId(),
                    p.getAccount().getId(),
                    p.getDirection().name(),
                    p.getAmount(),
                    p.getCurrency()
            );
        }
    }

    public record JournalEntryResponse(
            UUID id,
            String idempotencyKey,
            String description,
            Instant createdAt,
            List<PostingResponse> postings
    ) {
        static JournalEntryResponse from(JournalEntry entry) {
            return new JournalEntryResponse(
                    entry.getId(),
                    entry.getIdempotencyKey(),
                    entry.getDescription(),
                    entry.getCreatedAt(),
                    entry.getPostings().stream().map(PostingResponse::from).toList()
            );
        }
    }

    private Jwt currentJwt() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof Jwt jwt) {
            return jwt;
        }
        return null;
    }
}
