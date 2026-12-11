package ma.aquaops.assets.kafka;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import ma.aquaops.assets.model.Intervention;
import ma.aquaops.assets.model.MissionNotice;
import ma.aquaops.assets.repository.MissionNoticeRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/** Écrit le message dans la même transaction que la mission ; aucune émission avant commit. */
@Service
public class MissionNoticeQueue {
    private final MissionNoticeRepository repo;
    private final JsonMapper json;
    public MissionNoticeQueue(MissionNoticeRepository repo, JsonMapper json) {this.repo=repo;this.json=json;}
    @Transactional(propagation=Propagation.MANDATORY)
    public void enqueue(Intervention mission, String actor, String recipientId) {
        if (mission.assignedTo==null || mission.assignedTo.isBlank()) return;
        MissionNotice row=new MissionNotice(); row.id=UUID.randomUUID().toString();row.createdAt=Instant.now();
        Map<String,Object> event=new LinkedHashMap<>();
        event.put("eventVersion","1");event.put("eventType","INTERVENTION_ASSIGNED");event.put("eventId",row.id);
        event.put("interventionId",mission.id);event.put("incidentId",mission.incidentId);event.put("assignedTo",mission.assignedTo);
        if(recipientId!=null&&!recipientId.isBlank())event.put("recipientId",recipientId);
        event.put("actor",actor==null?"system":actor);event.put("occurredAt",row.createdAt.toString());
        row.payload=json.writeValueAsString(event); repo.save(row);
    }
}
