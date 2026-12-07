package ch.daniel.ledger.web;

import ch.daniel.ledger.service.PaymentService;
import ch.daniel.ledger.web.dto.JournalDtos.JournalEntryResponse;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/journal-entries")
public class JournalController {

    private final PaymentService paymentService;
    private final SecurityContextHelper securityHelper;

    public JournalController(PaymentService paymentService, SecurityContextHelper securityHelper) {
        this.paymentService = paymentService;
        this.securityHelper = securityHelper;
    }

    @GetMapping
    public List<JournalEntryResponse> listAllOperations() {
        Jwt jwt = securityHelper.currentJwt();
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (jwt != null && !securityHelper.isAdmin()) {
            throw new AccessDeniedException("Admin role required to view global journal entries");
        }
        return paymentService.getAllJournalEntries().stream()
                .map(JournalEntryResponse::from)
                .toList();
    }
}
