package ma.aquaops.notifications.center;

import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jwt.Jwt;

/** Construit le {@link Viewer} a partir de l'authentification Spring Security (jeton Keycloak). */
final class Viewers {

    private Viewers() {
    }

    static Viewer from(Authentication auth) {
        Set<String> roles = auth.getAuthorities().stream()
            .map(a -> a.getAuthority())
            .filter(a -> a.startsWith("ROLE_"))
            .map(a -> a.substring(5))
            .collect(Collectors.toUnmodifiableSet());
        String userId = auth.getName();
        String username = userId;
        if (auth.getPrincipal() instanceof Jwt jwt) {
            userId = jwt.getSubject() != null ? jwt.getSubject() : auth.getName();
            String preferred = jwt.getClaimAsString("preferred_username");
            username = preferred != null ? preferred : userId;
        }
        return new Viewer(userId, username, roles);
    }
}
