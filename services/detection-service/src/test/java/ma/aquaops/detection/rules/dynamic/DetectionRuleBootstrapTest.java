package ma.aquaops.detection.rules.dynamic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.boot.ApplicationArguments;
import tools.jackson.databind.json.JsonMapper;
import ma.aquaops.detection.threshold.ZoneThresholds;

class DetectionRuleBootstrapTest {

    @Test
    void createsVersionSnapshotForEachDefaultRule() {
        DetectionRuleRepository rules = mock(DetectionRuleRepository.class);
        DetectionRuleVersionRepository versions =
                mock(DetectionRuleVersionRepository.class);
        List<DetectionRuleEntity> savedRules = new ArrayList<>();
        List<DetectionRuleVersionEntity> savedVersions = new ArrayList<>();
        when(rules.count()).thenReturn(0L);
        when(rules.saveAll(anyList())).thenAnswer(invocation -> {
            savedRules.addAll(invocation.getArgument(0));
            return savedRules;
        });
        when(rules.findAllByOrderByRuleIdAsc()).thenAnswer(
                invocation -> savedRules);
        when(versions.existsById(any())).thenReturn(false);
        when(versions.save(any())).thenAnswer(invocation -> {
            DetectionRuleVersionEntity version = invocation.getArgument(0);
            savedVersions.add(version);
            return version;
        });

        DetectionRuleBootstrap bootstrap = new DetectionRuleBootstrap(
                rules,
                versions,
                JsonMapper.builder().build(),
                new ZoneThresholds(2.0, 40.0, 10, 10, 2.0));

        bootstrap.run(mock(ApplicationArguments.class));

        assertEquals(3, savedRules.size());
        assertEquals(3, savedVersions.size());
        assertTrue(savedVersions.stream().allMatch(version ->
                version.version == 1
                        && version.authoredBy.equals("system")
                        && version.snapshotJson.contains(version.ruleId)));
    }
}
