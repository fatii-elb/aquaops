package ma.aquaops.notifications.center;

import java.io.IOException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * Flux temps reel securise (contrat C4).
 * 1. POST /api/notifications/stream-ticket avec le jeton Keycloak -> ticket a usage unique (30 s).
 * 2. GET /api/notifications/subscribe?ticket=... -> flux SSE ; sans ticket valide : 401.
 * Reprise : Last-Event-ID (en-tete, envoye par le navigateur) ou lastEventId (parametre, quand le client
 * rouvre lui-meme le flux avec un nouveau ticket) : les notifications manquees sont renvoyees d'abord.
 * Le chemin /subscribe est conserve : le frontend nginx et le WAF le traitent deja sans mise en tampon.
 */
@RestController
@RequestMapping("/api/notifications")
public class NotificationStreamController {

    private static final int MAX_REPLAY = 100;

    private final StreamTicketService tickets;
    private final NotificationStreamHub hub;
    private final NotificationCenterService service;
    private final long timeoutMs;

    public NotificationStreamController(StreamTicketService tickets, NotificationStreamHub hub, NotificationCenterService service,
            @Value("${aquaops.notifications.stream-timeout-ms:1800000}") long timeoutMs) {
        this.tickets = tickets;
        this.hub = hub;
        this.service = service;
        this.timeoutMs = timeoutMs;
    }

    @PostMapping("/stream-ticket")
    public StreamTicketService.Ticket ticket(Authentication auth) {
        return tickets.issue(Viewers.from(auth));
    }

    @GetMapping(path = "/subscribe", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter subscribe(@RequestParam(required = false) String ticket,
            @RequestHeader(name = "Last-Event-ID", required = false) String lastEventIdHeader,
            @RequestParam(name = "lastEventId", required = false) String lastEventIdParam) {
        Viewer viewer = tickets.redeem(ticket)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Ticket de flux absent, invalide ou expire"));
        SseEmitter emitter = hub.register(viewer, timeoutMs);
        try {
            // Premier message : confirme l'ouverture (le navigateur declenche onopen des les en-tetes).
            emitter.send(SseEmitter.event().comment("connecte"));
        } catch (IOException e) {
            emitter.completeWithError(e);
            return emitter;
        }
        Long lastEventId = parseId(lastEventIdHeader != null ? lastEventIdHeader : lastEventIdParam);
        if (lastEventId != null) {
            for (NotificationDto missed : service.since(viewer, lastEventId, MAX_REPLAY)) {
                if (!hub.send(emitter, missed)) {
                    break;
                }
            }
        }
        return emitter;
    }

    private static Long parseId(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            long id = Long.parseLong(value.trim());
            return id >= 0 ? id : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
