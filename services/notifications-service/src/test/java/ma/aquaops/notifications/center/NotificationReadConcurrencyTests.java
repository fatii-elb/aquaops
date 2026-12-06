package ma.aquaops.notifications.center;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * T-12 : « marquer lu » idempotent sous concurrence. Une autre requete du meme utilisateur (double clic, cloche et
 * page) enregistre la lecture entre la verification et l'insertion : l'index unique (notification, utilisateur)
 * refuse la seconde ligne. Avant la correction, l'API repondait 500 ; desormais la notification est simplement lue.
 * La course est reproduite de facon deterministe : le depot des lectures est enveloppe pour inserer la ligne
 * « concurrente » au bon moment (Mockito ne sait pas espionner le proxy d'un depot Spring Data).
 */
@SpringBootTest(properties = "spring.kafka.listener.auto-startup=false")
class NotificationReadConcurrencyTests {

    private static final Instant T0 = Instant.parse("2026-12-05T10:00:00Z");
    private static final Viewer OPERATEUR = new Viewer("sub-op1", "operateur1", Set.of("operateur"));

    @Autowired NotificationRepository notifications;
    @Autowired NotificationReadRepository reads;
    @Autowired NotificationStreamHub hub;
    @Autowired JdbcTemplate jdbc;
    @MockitoBean JavaMailSender mailSender;

    @BeforeEach
    void clean() {
        jdbc.update("delete from notification_read");
        notifications.deleteAll();
    }

    private long save(String key, long offset) {
        NotificationEntity n = new NotificationEntity();
        n.type = "INCIDENT_CREATED";
        n.category = "INCIDENT";
        n.severity = "HIGH";
        n.severityRank = NotificationFactory.severityRank("HIGH");
        n.title = "Incident " + key;
        n.message = "Incident " + key + " ouvert.";
        n.source = "incident-events";
        n.zoneId = 3;
        n.occurredAt = T0.plusSeconds(offset);
        n.createdAt = n.occurredAt;
        n.dedupKey = key;
        n.payload = "{}";
        return notifications.save(n).id;
    }

    /** Service dont le depot des lectures execute « avant » juste avant la premiere ecriture (save*). */
    private NotificationCenterService serviceAvecCourse(Runnable avant) {
        AtomicBoolean fait = new AtomicBoolean();
        NotificationReadRepository enveloppe = (NotificationReadRepository) Proxy.newProxyInstance(
            NotificationReadRepository.class.getClassLoader(), new Class<?>[] {NotificationReadRepository.class},
            (proxy, method, args) -> {
                if (method.getName().startsWith("save") && fait.compareAndSet(false, true)) {
                    avant.run();
                }
                try {
                    return method.invoke(reads, args);
                } catch (InvocationTargetException e) {
                    throw e.getCause();
                }
            });
        return new NotificationCenterService(notifications, enveloppe, hub, Clock.fixed(T0, ZoneOffset.UTC), Duration.ofMinutes(10));
    }

    private void lueAilleurs(long notificationId) {
        jdbc.update("insert into notification_read (notification_id, user_id, read_at) values (?, ?, ?)",
            notificationId, OPERATEUR.userId(), java.sql.Timestamp.from(T0));
    }

    @Test
    void marquerLuEnConcurrenceNeProvoquePasDErreur() {
        long id = save("n1", 0);
        // La verification « deja lue ? » a lieu, puis l'autre requete insere sa ligne avant notre insertion.
        NotificationCenterService service = serviceAvecCourse(() -> lueAilleurs(id));

        Optional<NotificationDto> result = service.setRead(OPERATEUR, id, true);

        assertThat(result).isPresent();
        assertThat(result.get().read()).isTrue();
        assertThat(jdbc.queryForObject("select count(*) from notification_read", Integer.class)).isEqualTo(1);
    }

    @Test
    void toutMarquerLuEnConcurrenceTermineLeTravail() {
        long a = save("n1", 0);
        save("n2", 60);
        save("n3", 120);
        // Pendant le premier lot, une autre requete marque « a » comme lue.
        NotificationCenterService service = serviceAvecCourse(() -> lueAilleurs(a));

        int updated = service.markAllRead(OPERATEUR, NotificationQuery.none());

        assertThat(updated).isEqualTo(2);
        assertThat(service.summary(OPERATEUR).unread()).isZero();
        assertThat(jdbc.queryForObject("select count(*) from notification_read", Integer.class)).isEqualTo(3);
    }
}
