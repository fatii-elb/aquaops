package ma.aquaops.notifications;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Ancienne API (Sprint 2-3) : liste de textes en memoire, gardee pour les scripts existants (RC-01, tests de charge).
 * Elle demande desormais un jeton. Le flux temps reel et la liste paginee sont dans le paquet center (T-11).
 * @deprecated utiliser GET /api/notifications (liste paginee et filtree).
 */
@Deprecated
@RestController
@RequestMapping("/api/notifications")
public class NotificationController {

    private final NotificationService notificationService;

    public NotificationController(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    public void sendNotification(String message) {
        notificationService.addNotification(message);
    }

    @GetMapping("/list")
    public List<String> getNotifications() {
        return notificationService.getNotifications();
    }
}
