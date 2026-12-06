
package ma.aquaops.detection.config;

import ma.aquaops.detection.engine.AnomalyRecoveryListener;
import ma.aquaops.detection.engine.DetectionEngine;
import ma.aquaops.detection.rules.LeakRule;
import ma.aquaops.detection.rules.LowLevelRule;
import ma.aquaops.detection.rules.PumpFaultRule;
import ma.aquaops.detection.rules.Rule;
import ma.aquaops.detection.rules.WaterQualityRule;
import ma.aquaops.detection.threshold.ThresholdProvider;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;
import java.util.List;

@Configuration
public class DetectionConfig {

    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    public PumpFaultRule pumpFaultRule(Clock clock) {
        return new PumpFaultRule(clock);
    }

    @Bean
    public LeakRule leakRule(
            Clock clock,
            ThresholdProvider thresholds) {

        // Seuils par zone (FR-13), recharges sans redemarrage
        return new LeakRule(thresholds, clock);
    }

    @Bean
    public LowLevelRule lowLevelRule(
            Clock clock,
            ThresholdProvider thresholds) {

        // Niveau de reservoir bas (FR-12)
        return new LowLevelRule(thresholds, clock);
    }

    @Bean
    public WaterQualityRule waterQualityRule(
            Clock clock,
            @Value("${detection.water-quality.ph-min:6.5}") double phMin,
            @Value("${detection.water-quality.ph-max:8.5}") double phMax,
            @Value("${detection.water-quality.turbidity-max:0.5}") double turbidityMax,
            @Value("${detection.water-quality.chlorine-min:0.2}") double chlorineMin,
            @Value("${detection.water-quality.chlorine-max:1.0}") double chlorineMax) {

        // Qualite de l'eau : pH, turbidite (NTU), chlore libre (mg/L)
        return new WaterQualityRule(
                new WaterQualityRule.Bounds(phMin, phMax),
                new WaterQualityRule.Bounds(null, turbidityMax),
                new WaterQualityRule.Bounds(chlorineMin, chlorineMax),
                clock);
    }

    @Bean
    public DetectionEngine detectionEngine(
            List<Rule> rules,
            ObjectProvider<AnomalyRecoveryListener> recoveryListener) {

        DetectionEngine engine = new DetectionEngine(rules);
        recoveryListener.ifAvailable(engine::setRecoveryListener);
        return engine;
    }
}
