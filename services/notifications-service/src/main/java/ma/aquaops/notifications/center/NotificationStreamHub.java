package ma.aquaops.notifications.center;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * Clients connectes au flux temps reel. Chaque client ne recoit que les notifications qu'il a le droit de voir.
 * L'identifiant SSE de chaque message est celui de la notification : le navigateur le renvoie (Last-Event-ID)
 * pour reprendre la ou il s'etait arrete.
 */
@Component
public class NotificationStreamHub {

    private static final Logger log = LoggerFactory.getLogger(NotificationStreamHub.class);
    public static final String EVENT_NAME = "notification";

    private record Client(SseEmitter emitter, Viewer viewer) {
    }

    private final List<Client> clients = new CopyOnWriteArrayList<>();

    public SseEmitter register(Viewer viewer, long timeoutMs) {
        SseEmitter emitter = new SseEmitter(timeoutMs);
        Client client = new Client(emitter, viewer);
        clients.add(client);
        emitter.onCompletion(() -> clients.remove(client));
        emitter.onTimeout(() -> clients.remove(client));
        emitter.onError(e -> clients.remove(client));
        return emitter;
    }

    /** Envoie une notification precise (reprise apres reconnexion). */
    public boolean send(SseEmitter emitter, NotificationDto dto) {
        try {
            emitter.send(SseEmitter.event().id(String.valueOf(dto.id())).name(EVENT_NAME).data(dto, MediaType.APPLICATION_JSON));
            return true;
        } catch (IOException | IllegalStateException e) {
            return false;
        }
    }

    public void publish(NotificationEntity n) {
        NotificationDto dto = NotificationDto.of(n, null, false);
        for (Client client : clients) {
            if (client.viewer().canSee(n) && !send(client.emitter(), dto)) {
                clients.remove(client);
            }
        }
    }

    /** Commentaire SSE toutes les 20 s : garde la connexion ouverte a travers le WAF et la passerelle. */
    @Scheduled(fixedDelayString = "${aquaops.notifications.heartbeat-ms:20000}")
    public void heartbeat() {
        for (Client client : clients) {
            try {
                client.emitter().send(SseEmitter.event().comment("keepalive"));
            } catch (IOException | IllegalStateException e) {
                clients.remove(client);
                log.debug("Client du flux deconnecte");
            }
        }
    }

    public int connectedClients() {
        return clients.size();
    }
}
