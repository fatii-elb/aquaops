package ma.aquaops.assets.model;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name="mission_notice_outbox")
public class MissionNotice {
    @Id @Column(length=36) public String id;
    @Column(nullable=false, columnDefinition="TEXT") public String payload;
    @Column(nullable=false) public Instant createdAt;
}
