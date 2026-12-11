package ma.aquaops.assets.kafka;

import java.util.concurrent.TimeUnit;
import ma.aquaops.assets.repository.MissionNoticeRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Livraison au moins une fois : la notification déduplique l'eventId. Un seul réplica Assets en recette. */
@Component
@ConditionalOnProperty(name="aquaops.missions.publisher.enabled",havingValue="true",matchIfMissing=true)
public class MissionNoticePublisher {
    private static final Logger log=LoggerFactory.getLogger(MissionNoticePublisher.class);
    private final MissionNoticeRepository repo;
    private final KafkaTemplate<String,String> kafka;
    public MissionNoticePublisher(MissionNoticeRepository repo,KafkaTemplate<String,String> kafka){this.repo=repo;this.kafka=kafka;}
    @Scheduled(fixedDelayString="${aquaops.missions.publisher.delay-ms:3000}",initialDelay=5000)
    public void publish(){
        for(var row:repo.findTop20ByOrderByCreatedAtAsc()){
            try {kafka.send("intervention-events",row.id,row.payload).get(10,TimeUnit.SECONDS);repo.deleteById(row.id);}
            catch(InterruptedException e){Thread.currentThread().interrupt();return;}
            catch(Exception e){log.warn("Émission mission différée ; événement conservé dans l'outbox ({})",e.getClass().getSimpleName());return;}
        }
    }
}
