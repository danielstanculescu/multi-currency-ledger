package ch.daniel.ledger.web;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;

@Component
public class SecurityContextHelper {

    public Jwt currentJwt() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof Jwt jwt) {
            return jwt;
        }
        return null;
    }

    public boolean isAdmin() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null) {
            return false;
        }
        return auth.getAuthorities().stream()
                .anyMatch(a -> "ROLE_ADMIN".equals(a.getAuthority()));
    }

    public String currentActorName() {
        Jwt jwt = currentJwt();
        if (jwt == null) {
            return "SYSTEM_ADMIN";
        }
        String preferredUsername = jwt.getClaimAsString("preferred_username");
        return (preferredUsername != null && !preferredUsername.isBlank())
                ? preferredUsername
                : jwt.getSubject();
    }
}