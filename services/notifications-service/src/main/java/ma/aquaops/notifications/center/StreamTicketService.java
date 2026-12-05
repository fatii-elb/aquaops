package ma.aquaops.notifications.center;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Tickets du flux temps reel (contrat C4). EventSource ne sait pas envoyer d'en-tete Authorization :
 * le client authentifie demande un ticket (POST avec son jeton), puis ouvre le flux avec ce ticket dans l'URL.
 * Le ticket est aleatoire, a usage unique et de courte duree : le jeton Keycloak n'apparait jamais dans une URL
 * ni dans les journaux du WAF ou de la passerelle.
 * Limite : tickets gardes en memoire, valables sur l'instance qui les a emis (le service tourne en un exemplaire).
 */
@Service
public class StreamTicketService {

    public record Ticket(String value, Instant expiresAt) {
    }

    private record Entry(Viewer viewer, Instant expiresAt) {
    }

    private final SecureRandom random = new SecureRandom();
    private final Map<String, Entry> tickets = new ConcurrentHashMap<>();
    private final Clock clock;
    private final Duration ttl;

    public StreamTicketService(Clock clock, @Value("${aquaops.notifications.stream-ticket-ttl:PT30S}") Duration ttl) {
        this.clock = clock;
        this.ttl = ttl;
    }

    public Ticket issue(Viewer viewer) {
        purgeExpired();
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String value = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        Instant expiresAt = clock.instant().plus(ttl);
        tickets.put(value, new Entry(viewer, expiresAt));
        return new Ticket(value, expiresAt);
    }

    /** Consomme le ticket : vide s'il est inconnu, deja utilise ou expire. */
    public Optional<Viewer> redeem(String value) {
        if (value == null || value.isBlank()) {
            return Optional.empty();
        }
        Entry entry = tickets.remove(value);
        if (entry == null || !clock.instant().isBefore(entry.expiresAt())) {
            return Optional.empty();
        }
        return Optional.of(entry.viewer());
    }

    int size() {
        return tickets.size();
    }

    private void purgeExpired() {
        Instant now = clock.instant();
        tickets.values().removeIf(e -> !now.isBefore(e.expiresAt()));
    }
}
