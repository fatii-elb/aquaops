package ma.aquaops.assets.repository;
import java.util.List;
import ma.aquaops.assets.model.MissionNotice;
import org.springframework.data.jpa.repository.JpaRepository;
public interface MissionNoticeRepository extends JpaRepository<MissionNotice,String> {
    List<MissionNotice> findTop20ByOrderByCreatedAtAsc();
}
