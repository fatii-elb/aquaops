package ma.aquaops.notifications;

import org.springframework.stereotype.Service;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

@Service
public class NotificationService {

    // Thread-safe : le listener Kafka et le test tournent dans des threads différents
    private final List<String> notifications = new CopyOnWriteArrayList<>();

    private static final int MAX = 1000;

    public void addNotification(String message) {
        notifications.add(message);
        // Liste en memoire bornee : les plus anciennes sont retirees (l'historique complet est en base, T-11).
        while (notifications.size() > MAX) {
            notifications.remove(0);
        }
    }

    public List<String> getNotifications() {
        return notifications;
    }
}
