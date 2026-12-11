package ma.aquaops.notifications.center;
import static org.assertj.core.api.Assertions.assertThat;
import java.time.Instant;
import java.util.Set;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
class MissionNoticeTests {
    private final JsonMapper json=JsonMapper.builder().build();
    @Test void missionCibleeEtCleStable(){
        String body="""
            {"eventVersion":"1","eventType":"INTERVENTION_ASSIGNED","eventId":"cf0e0d40-67a6-4c14-bd29-7540886f462d","interventionId":8,"incidentId":5,"assignedTo":"tech1","recipientId":"a","actor":"sup1","occurredAt":"2026-12-11T19:00:00Z"}
            """;
        var n=NotificationFactory.fromMissionEvent(json.readTree(body),body,Instant.now()).orElseThrow();
        assertThat(n.title).isEqualTo("Nouvelle mission INT-8");
        assertThat(n.dedupKey).isEqualTo("mission:cf0e0d40-67a6-4c14-bd29-7540886f462d");
        assertThat(new Viewer("a","tech1",Set.of("technicien")).canSee(n)).isTrue();
        assertThat(new Viewer("b","tech2",Set.of("technicien")).canSee(n)).isFalse();
        assertThat(new Viewer("b","tech1",Set.of("technicien")).canSee(n)).isFalse();
        assertThat(new Viewer("admin","admin",Set.of("administrateur")).canSee(n)).isFalse();
        assertThat(NotificationFactory.fromMissionEvent(json.readTree(body.replace("tech1","")),body,Instant.now())).isEmpty();
    }
}
