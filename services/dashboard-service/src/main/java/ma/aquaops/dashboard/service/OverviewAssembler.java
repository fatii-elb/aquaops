package ma.aquaops.dashboard.service;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import ma.aquaops.dashboard.client.Downstream;
import ma.aquaops.dashboard.config.DashboardProperties;
import ma.aquaops.dashboard.service.DashboardOverview.AnomalySection;
import ma.aquaops.dashboard.service.DashboardOverview.IncidentSection;
import ma.aquaops.dashboard.service.DashboardOverview.Kpis;
import ma.aquaops.dashboard.service.DashboardOverview.Reservoirs;
import ma.aquaops.dashboard.service.DashboardOverview.SourceStatus;
import ma.aquaops.dashboard.service.DashboardOverview.TankStatus;
import ma.aquaops.dashboard.service.DashboardOverview.WaterQuality;
import ma.aquaops.dashboard.service.DashboardOverview.ZoneStatus;

/**
 * Calculs du Dashboard a partir des reponses des services (fonctions pures, sans appel reseau : testees sur un
 * jeu de donnees connu). Une source en panne donne des valeurs nulles a l'endroit qu'elle alimente, jamais zero.
 */
public final class OverviewAssembler {

    public static final String NORMAL = "NORMAL";
    public static final String ALERTE = "ALERTE";
    public static final String CRITIQUE = "CRITIQUE";
    public static final String INCONNU = "INCONNU";

    public static final String ACTIF = "ACTIF";
    public static final String SILENCIEUX = "SILENCIEUX";

    private OverviewAssembler() {
    }

    /** Etat de chaque capteur connu du service des actifs (filtre de zone applique). */
    public static List<SensorStatus> sensorStates(DashboardFilter f, Instant now, long silenceSeconds,
                                                  List<Downstream.Sensor> sensors,
                                                  Fetched<List<Downstream.LatestReading>> latest,
                                                  Fetched<Downstream.AnomalyStats> anomalies) {
        Map<Long, Downstream.LatestReading> bySensor = latest.isOk()
                ? latest.value().stream().collect(Collectors.toMap(Downstream.LatestReading::sensorId,
                        Function.identity(), (a, b) -> a.measuredAt().isAfter(b.measuredAt()) ? a : b))
                : Map.of();
        Set<Long> silentBySensorAnomaly = anomalies.isOk() && anomalies.value().silentSensorIds() != null
                ? new HashSet<>(anomalies.value().silentSensorIds())
                : Set.of();
        Instant limit = now.minus(Duration.ofSeconds(silenceSeconds));

        return sensors.stream()
                .filter(s -> f.zoneId() == null || s.zoneId() == f.zoneId())
                .sorted(Comparator.comparingLong(Downstream.Sensor::id))
                .map(s -> {
                    Downstream.LatestReading r = bySensor.get(s.id());
                    String state;
                    if (!latest.isOk()) {
                        state = silentBySensorAnomaly.contains(s.id()) ? SILENCIEUX : INCONNU;
                    } else if (r == null || r.measuredAt().isBefore(limit) || silentBySensorAnomaly.contains(s.id())) {
                        state = SILENCIEUX;
                    } else {
                        state = ACTIF;
                    }
                    return new SensorStatus(s.id(), s.name(), s.type(), s.zoneId(), state,
                            r == null ? null : r.value(), r == null ? null : r.unit(),
                            r == null ? null : r.pumpState(), r == null ? null : r.measuredAt());
                })
                .toList();
    }

    public static DashboardOverview assemble(DashboardFilter f, Instant now, long silenceSeconds,
                                             Fetched<List<Downstream.Zone>> zones,
                                             Fetched<List<Downstream.Sensor>> sensors,
                                             Fetched<Downstream.IncidentStats> incidents,
                                             Fetched<Downstream.AnomalyStats> anomalies,
                                             Fetched<List<Downstream.LatestReading>> latest) {
        return assemble(f, now, silenceSeconds, zones, sensors, incidents, anomalies, latest,
                Fetched.ok(List.of()), DEFAULT_QUALITY);
    }

    /** Bornes par defaut de la qualite de l'eau (identiques a detection-service). */
    public static final DashboardProperties.WaterQuality DEFAULT_QUALITY =
            new DashboardProperties.WaterQuality(6.5, 8.5, 0.5, 0.2, 1.0);

    public static DashboardOverview assemble(DashboardFilter f, Instant now, long silenceSeconds,
                                             Fetched<List<Downstream.Zone>> zones,
                                             Fetched<List<Downstream.Sensor>> sensors,
                                             Fetched<Downstream.IncidentStats> incidents,
                                             Fetched<Downstream.AnomalyStats> anomalies,
                                             Fetched<List<Downstream.LatestReading>> latest,
                                             Fetched<List<Downstream.Tank>> tanks,
                                             DashboardProperties.WaterQuality bounds) {
        List<SensorStatus> sensorStates = sensors.isOk()
                ? sensorStates(f, now, silenceSeconds, sensors.value(), latest, anomalies)
                : List.of();

        List<ZoneStatus> zoneStates = zones.isOk()
                ? zones.value().stream()
                        .filter(z -> f.zoneId() == null || z.id() == f.zoneId())
                        .sorted(Comparator.comparingLong(Downstream.Zone::id))
                        .map(z -> zoneStatus(z, sensorStates, incidents, anomalies, latest))
                        .toList()
                : List.of();

        Map<String, Integer> zonesByState = null;
        if (zones.isOk()) {
            zonesByState = new LinkedHashMap<>();
            for (String s : List.of(NORMAL, ALERTE, CRITIQUE)) {
                zonesByState.put(s, 0);
            }
            for (ZoneStatus z : zoneStates) {
                zonesByState.merge(z.state(), 1, Integer::sum);
            }
        }

        Integer active = null;
        Integer silent = null;
        if (sensors.isOk() && latest.isOk()) {
            active = (int) sensorStates.stream().filter(s -> ACTIF.equals(s.state())).count();
            silent = (int) sensorStates.stream().filter(s -> SILENCIEUX.equals(s.state())).count();
        }
        Downstream.IncidentStats inc = incidents.value();
        Downstream.AnomalyStats an = anomalies.value();
        Kpis kpis = new Kpis(
                inc == null ? null : inc.open(),
                inc == null ? null : inc.openCritical(),
                inc == null ? null : inc.unassigned(),
                inc == null ? null : inc.meanResolutionSeconds(),
                an == null ? null : an.open(),
                active, silent,
                sensors.isOk() ? sensorStates.size() : null,
                zonesByState);

        IncidentSection incidentSection = inc == null ? null : new IncidentSection(inc.total(), inc.resolved(),
                inc.byStatus(), inc.byPriority(), inc.byDay(), inc.recent());
        AnomalySection anomalySection = an == null ? null : new AnomalySection(an.total(), an.resolved(),
                an.byType(), an.bySeverity(), an.byDay());

        Map<String, SourceStatus> sources = new LinkedHashMap<>();
        sources.put("assets", status(zones.isOk() && sensors.isOk() && tanks.isOk() ? null
                : zones.error() != null ? zones.error() : sensors.error() != null ? sensors.error() : tanks.error()));
        sources.put("incidents", status(incidents.error()));
        sources.put("detection", status(anomalies.error()));
        sources.put("telemetry", status(latest.error()));

        return new DashboardOverview(now, f, kpis, incidentSection, anomalySection, zoneStates, sources,
                waterQuality(f, latest, bounds),
                sensors.isOk() && tanks.isOk() ? reservoirs(f, sensors.value(), tanks.value(), latest) : null);
    }

    /** Qualite de l'eau (filtre de zone applique) a partir des dernieres mesures. */
    static WaterQuality waterQuality(DashboardFilter f, Fetched<List<Downstream.LatestReading>> latest,
                                     DashboardProperties.WaterQuality b) {
        if (!latest.isOk()) {
            return null;
        }
        List<Downstream.LatestReading> readings = latest.value().stream()
                .filter(r -> f.zoneId() == null || r.zoneId() == f.zoneId())
                .filter(r -> QUALITY_TYPES.contains(r.type()) && r.value() != null)
                .toList();
        if (readings.isEmpty()) {
            return null;
        }
        List<String> outOfRange = new ArrayList<>();
        for (Downstream.LatestReading r : readings) {
            double v = r.value();
            boolean bad = switch (r.type()) {
                case "PH" -> v < b.phMin() || v > b.phMax();
                case "TURBIDITY" -> v > b.turbidityMax();
                default -> v < b.chlorineMin() || v > b.chlorineMax();
            };
            if (bad && !outOfRange.contains(r.type())) {
                outOfRange.add(r.type());
            }
        }
        Instant measuredAt = readings.stream().map(Downstream.LatestReading::measuredAt).filter(Objects::nonNull)
                .max(Comparator.naturalOrder()).orElse(null);
        return new WaterQuality(average(readings, "PH"), average(readings, "TURBIDITY"),
                average(readings, "CHLORINE"), outOfRange.isEmpty() ? "CONFORME" : "NON_CONFORME",
                List.copyOf(outOfRange), measuredAt);
    }

    /** Remplissage des reservoirs (filtre de zone applique). */
    static Reservoirs reservoirs(DashboardFilter f, List<Downstream.Sensor> sensors, List<Downstream.Tank> tanks,
                                 Fetched<List<Downstream.LatestReading>> latest) {
        Map<Long, Downstream.LatestReading> bySensor = new HashMap<>();
        if (latest.isOk()) {
            for (Downstream.LatestReading r : latest.value()) {
                bySensor.merge(r.sensorId(), r, (a, c) -> a.measuredAt().isAfter(c.measuredAt()) ? a : c);
            }
        }
        List<TankStatus> list = new ArrayList<>();
        double weighted = 0;
        double weight = 0;
        double stored = 0;
        double capacity = 0;
        boolean anyStored = false;
        for (Downstream.Tank t : (tanks == null ? List.<Downstream.Tank>of() : tanks).stream().filter(t -> f.zoneId() == null || t.zoneId() == f.zoneId())
                .sorted(Comparator.comparingLong(Downstream.Tank::id)).toList()) {
            Downstream.LatestReading level = sensors.stream()
                    .filter(s -> "LEVEL".equals(s.type()) && "TANK".equals(s.assetType())
                            && s.assetId() != null && s.assetId() == t.id())
                    .map(s -> bySensor.get(s.id()))
                    .filter(r -> r != null && r.value() != null)
                    .max(Comparator.comparing(Downstream.LatestReading::measuredAt))
                    .orElse(null);
            Double levelM = level == null ? null : level.value();
            Double exact = levelM != null && t.heightM() != null && t.heightM() > 0
                    ? Math.max(0, Math.min(100, levelM / t.heightM() * 100))
                    : null;
            Double fill = exact == null ? null : round1(exact);
            Double volume = exact != null && t.capacityM3() != null ? round1(exact / 100 * t.capacityM3()) : null;
            if (t.capacityM3() != null) {
                capacity += t.capacityM3();
            }
            if (fill != null) {
                double w = t.capacityM3() != null ? t.capacityM3() : 1;
                weighted += exact * w;
                weight += w;
            }
            if (volume != null) {
                stored += volume;
                anyStored = true;
            }
            list.add(new TankStatus(t.id(), t.name(), t.zoneId(), t.capacityM3(), t.heightM(), levelM, fill, volume,
                    level == null ? null : level.measuredAt()));
        }
        return new Reservoirs(list.size(), weight > 0 ? round1(weighted / weight) : null,
                anyStored ? round1(stored) : null, capacity > 0 ? capacity : null, List.copyOf(list));
    }

    private static final Set<String> QUALITY_TYPES = Set.of("PH", "TURBIDITY", "CHLORINE");

    private static Double average(List<Downstream.LatestReading> readings, String type) {
        double[] values = readings.stream().filter(r -> type.equals(r.type()))
                .mapToDouble(Downstream.LatestReading::value).toArray();
        if (values.length == 0) {
            return null;
        }
        double sum = 0;
        for (double v : values) {
            sum += v;
        }
        return Math.round(sum / values.length * 100) / 100.0;
    }

    private static double round1(double v) {
        return Math.round(v * 10) / 10.0;
    }

    private static ZoneStatus zoneStatus(Downstream.Zone z, List<SensorStatus> sensors,
                                         Fetched<Downstream.IncidentStats> incidents,
                                         Fetched<Downstream.AnomalyStats> anomalies,
                                         Fetched<List<Downstream.LatestReading>> latest) {
        Downstream.ZoneCount inc = incidents.isOk() ? find(incidents.value().byZone(), z.id()) : null;
        Downstream.ZoneCount an = anomalies.isOk() ? find(anomalies.value().byZone(), z.id()) : null;
        List<SensorStatus> mine = sensors.stream().filter(s -> s.zoneId() == z.id()).toList();
        int silent = (int) mine.stream().filter(s -> SILENCIEUX.equals(s.state())).count();
        int active = (int) mine.stream().filter(s -> ACTIF.equals(s.state())).count();

        long openInc = inc == null ? 0 : inc.open();
        long critInc = inc == null ? 0 : inc.openCritical();
        long openAn = an == null ? 0 : an.open();
        long critAn = an == null ? 0 : an.openCritical();

        String state;
        if (!incidents.isOk() && !anomalies.isOk()) {
            state = INCONNU;
        } else if (critInc > 0 || critAn > 0) {
            state = CRITIQUE;
        } else if (openInc > 0 || openAn > 0 || silent > 0) {
            state = ALERTE;
        } else {
            state = NORMAL;
        }

        List<Downstream.LatestReading> readings = latest.isOk()
                ? latest.value().stream().filter(r -> r.zoneId() == z.id()).toList()
                : List.of();
        Double pressure = numbers(readings, "PRESSURE").min(Double::compare).orElse(null);
        Double flow = numbers(readings, "FLOW").max(Double::compare).orElse(null);
        Double level = numbers(readings, "LEVEL").min(Double::compare).orElse(null);
        List<String> pumps = readings.stream().filter(r -> "PUMP_STATE".equals(r.type()))
                .map(Downstream.LatestReading::pumpState).filter(Objects::nonNull).toList();
        String pump = pumps.isEmpty() ? null : pumps.contains("FAULT") ? "FAULT" : "NORMAL";
        Instant updatedAt = readings.stream().map(Downstream.LatestReading::measuredAt)
                .max(Comparator.naturalOrder()).orElse(null);

        return new ZoneStatus(z.id(), z.name(), state, openInc, critInc, openAn, mine.size(), active, silent,
                pressure, flow, level, pump, updatedAt);
    }

    private static java.util.stream.Stream<Double> numbers(List<Downstream.LatestReading> readings, String type) {
        return readings.stream().filter(r -> type.equals(r.type()) && r.value() != null)
                .map(Downstream.LatestReading::value);
    }

    private static Downstream.ZoneCount find(List<Downstream.ZoneCount> counts, long zoneId) {
        if (counts == null) {
            return null;
        }
        Map<Long, Downstream.ZoneCount> map = new HashMap<>();
        counts.forEach(c -> map.put(c.zoneId(), c));
        return map.get(zoneId);
    }

    private static SourceStatus status(String error) {
        return error == null ? SourceStatus.UP : SourceStatus.down(error);
    }
}
