package ch.daniel.ledger.web;

import ch.daniel.ledger.domain.FxRate;
import ch.daniel.ledger.service.FxRateService;
import ch.daniel.ledger.web.dto.FxDtos.FxQuoteResponse;
import ch.daniel.ledger.web.dto.FxDtos.FxRateResponse;
import ch.daniel.ledger.web.dto.FxDtos.UpdateFxRateRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.List;

@RestController
@RequestMapping("/api/v1")
public class FxRateController {

    private final FxRateService fxRateService;
    private final SecurityContextHelper securityHelper;

    public FxRateController(FxRateService fxRateService, SecurityContextHelper securityHelper) {
        this.fxRateService = fxRateService;
        this.securityHelper = securityHelper;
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

    @GetMapping("/fx/rates")
    public List<FxRateResponse> listActiveFxRates() {
        return fxRateService.getAllLatestRates().stream()
                .map(FxRateResponse::from)
                .toList();
    }

    @PostMapping("/admin/fx-rates")
    public ResponseEntity<FxRateResponse> updateFxRate(
            @Valid @RequestBody UpdateFxRateRequest request
    ) {
        Jwt jwt = securityHelper.currentJwt();
        if (jwt != null && !securityHelper.isAdmin()) {
            throw new AccessDeniedException("Admin role required to update treasury FX rates");
        }

        String actor = securityHelper.currentActorName();

        FxRate updated = fxRateService.publishRate(
                request.currencyPair(),
                request.midRate(),
                request.spreadBps(),
                actor
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(FxRateResponse.from(updated));
    }
}
