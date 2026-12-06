package ma.aquaops.detection.ruleadmin;

import java.util.List;
import ma.aquaops.detection.threshold.ThresholdService;
import ma.aquaops.detection.threshold.ZoneThresholdEntity;
import ma.aquaops.detection.threshold.ZoneThresholds;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * Au demarrage : cree les bornes de surete manquantes et les quatre modeles par defaut a partir des seuils en vigueur
 * (aucune valeur nouvelle : ce sont celles de la configuration et des seuils par zone existants). Les zones qui
 * avaient des seuils personnalises recoivent la surcharge equivalente. Idempotent : ne modifie jamais l'existant.
 * Une erreur ici est journalisee et n'empeche pas le service de demarrer.
 */
@Component
public class RuleBootstrap implements ApplicationRunner {

    public static final String LEAK = "LEAK_PROBABLE";
    public static final String LOW_LEVEL = "LOW_LEVEL";
    public static final String SILENCE = "SENSOR_SILENCE";
    public static final String PUMP = "PUMP_FAULT";

    private static final Logger log = LoggerFactory.getLogger(RuleBootstrap.class);
    private static final String REASON = "Valeurs initiales reprises de la configuration existante";
    private static final String REASON_ALIGN = "Alignement sur la regle effectivement evaluee par le moteur";

    /** Fenetre d'evaluation de chaque condition dans le moteur (DetectionRuleBootstrap) : 30 s, non modifiable. */
    static final long ENGINE_WINDOW_SECONDS = 30L;
    /** La fuite exige au moins deux mesures de pression dans la fenetre (DetectionRuleBootstrap). */
    static final int ENGINE_LEAK_MIN_PRESSURE_SAMPLES = 2;

    private final RuleBoundsRepository bounds;
    private final RuleAdminService service;
    private final ThresholdService thresholds;
    private final boolean seedEnabled;
    private final double pressureMin, pressureMax, flowMin, flowMax, levelMin, levelMax;
    private final long pressureMinDuration, flowMinDuration, levelMinDuration;

    public RuleBootstrap(RuleBoundsRepository bounds, RuleAdminService service, ThresholdService thresholds,
                         @Value("${detection.rules.seed.enabled:true}") boolean seedEnabled,
                         @Value("${detection.rules.bounds.pressure.min:0}") double pressureMin,
                         @Value("${detection.rules.bounds.pressure.max:16}") double pressureMax,
                         @Value("${detection.rules.bounds.pressure.min-duration-seconds:1}") long pressureMinDuration,
                         @Value("${detection.rules.bounds.flow.min:0}") double flowMin,
                         @Value("${detection.rules.bounds.flow.max:1000}") double flowMax,
                         @Value("${detection.rules.bounds.flow.min-duration-seconds:1}") long flowMinDuration,
                         @Value("${detection.rules.bounds.level.min:0}") double levelMin,
                         @Value("${detection.rules.bounds.level.max:50}") double levelMax,
                         @Value("${detection.rules.bounds.level.min-duration-seconds:1}") long levelMinDuration) {
        this.bounds = bounds;
        this.service = service;
        this.thresholds = thresholds;
        this.seedEnabled = seedEnabled;
        this.pressureMin = pressureMin;
        this.pressureMax = pressureMax;
        this.pressureMinDuration = pressureMinDuration;
        this.flowMin = flowMin;
        this.flowMax = flowMax;
        this.flowMinDuration = flowMinDuration;
        this.levelMin = levelMin;
        this.levelMax = levelMax;
        this.levelMinDuration = levelMinDuration;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!seedEnabled) {
            return;
        }
        try {
            seedBounds();
            seedTemplates(thresholds.defaults());
            for (ZoneThresholdEntity zone : thresholds.customZones()) {
                seedZoneOverrides(zone);
            }
        } catch (RuntimeException e) {
            log.error("Amorcage des regles de detection interrompu : {}", e.toString());
        }
    }

    private void seedBounds() {
        put("PRESSURE", pressureMin, pressureMax, pressureMinDuration, "bar");
        put("FLOW", flowMin, flowMax, flowMinDuration, "m3/h");
        put("LEVEL", levelMin, levelMax, levelMinDuration, "m");
    }

    private void put(String quantity, double min, double max, long minDuration, String unit) {
        if (bounds.existsById(quantity)) {
            return;
        }
        RuleBounds b = new RuleBounds();
        b.quantity = quantity;
        b.minValue = min;
        b.maxValue = max;
        b.minDurationSeconds = minDuration;
        b.unit = unit;
        bounds.save(b);
    }

    private void seedTemplates(ZoneThresholds t) {
        for (RuleSnapshot s : templates(t, null)) {
            try {
                if (service.seed(s, REASON)) {
                    log.info("Modele de regle cree : {}", s.code());
                } else if (service.alignUntouchedTemplate(s, REASON_ALIGN)) {
                    log.info("Modele de regle realigne sur le moteur : {}", s.code());
                }
            } catch (RuntimeException e) {
                log.warn("Modele {} non cree : {}", s.code(), e.toString());
            }
        }
    }

    private void seedZoneOverrides(ZoneThresholdEntity zone) {
        // Les trois regles qui avaient un seuil par zone (la pompe n'en avait pas).
        for (RuleSnapshot s : templates(zone.toThresholds(), zone.zoneId)) {
            if (PUMP.equals(s.code())) {
                continue;
            }
            try {
                service.seed(s, REASON + " (seuils de la zone " + zone.zoneId + ")");
            } catch (RuntimeException e) {
                log.warn("Surcharge {} de la zone {} non creee : {}", s.code(), zone.zoneId, e.toString());
            }
        }
    }

    /**
     * Les quatre regles correspondant a ce que le moteur evalue reellement (DetectionRuleBootstrap) : une fois
     * recopiee par EngineRuleSync, une modification de valeur ne change rien d'autre dans la regle du moteur.
     * {@code zoneId} nul : modeles par defaut.
     *
     * <p>Seul ecart connu : la persistance du niveau bas vaut 1 s ici et 0 dans le moteur, car la borne de surete
     * de l'API (rule_bounds) impose au moins 1 s a une regle de seuil. SeedAlignmentTests le consigne.
     */
    static List<RuleSnapshot> templates(ZoneThresholds t, Integer zoneId) {
        // Fuite : la pression doit rester basse leakDurationSeconds (persistance PROPRE a cette condition, sur les
        // dernieres mesures) puis le debit doit etre eleve ; la persistance de la regle elle-meme est nulle.
        RuleSettings leak = new RuleSettings("AND", List.of(
                new RuleSettings.Condition("PRESSURE", "LT", t.leakMinPressure(), "LAST", ENGINE_WINDOW_SECONDS,
                        t.leakDurationSeconds(), ENGINE_LEAK_MIN_PRESSURE_SAMPLES),
                new RuleSettings.Condition("FLOW", "GT", t.leakMaxFlow(), "LAST", ENGINE_WINDOW_SECONDS)),
                ENGINE_WINDOW_SECONDS, 0L, null, null, null, null, null);
        RuleSettings level = new RuleSettings(null, List.of(
                new RuleSettings.Condition("LEVEL", "LT", t.tankMinLevel(), "LAST", ENGINE_WINDOW_SECONDS)),
                null, 1L, null, null, null, null, null);
        RuleSettings silence = new RuleSettings(null, null, null, null, null, null, null, t.silenceThresholdSeconds(), null);
        RuleSettings pump = new RuleSettings(null, null, null, 0L, null, null, null, null, "FAULT");
        return List.of(
                new RuleSnapshot(LEAK, "Fuite probable",
                        "Baisse persistante de la pression ET debit anormalement eleve dans la meme zone.",
                        RuleType.MULTI_CRITERIA, zoneId, "CRITICAL", true, leak),
                new RuleSnapshot(LOW_LEVEL, "Niveau bas",
                        "Niveau du reservoir sous le seuil minimal.",
                        RuleType.THRESHOLD, zoneId, "LOW", true, level),
                new RuleSnapshot(SILENCE, "Capteur silencieux",
                        "Aucune mesure recue d'un capteur depuis la duree indiquee.",
                        RuleType.SILENCE, zoneId, "MEDIUM", true, silence),
                new RuleSnapshot(PUMP, "D\u00e9faut de pompe",
                        "La pompe signale l'etat FAULT.",
                        RuleType.ASSET_STATE, zoneId, "HIGH", true, pump));
    }
}
