package ma.aquaops.notifications.center;

import java.time.Instant;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/** Flux de missions dédié : ne passe jamais par la diffusion texte historique. */
@Component
public class MissionEventsConsumer {
    private final NotificationCenterService center;
    private final JsonMapper json;
    public MissionEventsConsumer(NotificationCenterService center,JsonMapper json){this.center=center;this.json=json;}
    @KafkaListener(topics="intervention-events",groupId="notifications-service-missions",autoStartup="${aquaops.notifications.missions.enabled:true}")
    public void handle(String message,Acknowledgment ack){
        // Les erreurs de persistance remontent pour permettre le rejeu Kafka.
        tools.jackson.databind.JsonNode event;
        try {event=json.readTree(message);} catch(Exception e){ack.acknowledge();return;}
        if(event!=null) NotificationFactory.fromMissionEvent(event,message,Instant.now()).ifPresent(center::ingest);
        ack.acknowledge();
    }
}
