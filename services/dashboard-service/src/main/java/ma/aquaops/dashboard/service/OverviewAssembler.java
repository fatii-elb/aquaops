package ma.aquaops.dashboard.service;

import java.time.Duration;
import java.time.Instant;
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
import ma.aquaops.dashboard.service.DashboardOverview.AnomalySection;
import ma.aquaops.dashboard.service.DashboardOverview.IncidentSection;
import ma.aquaops.dashboard.service.DashboardOverview.Kpis;
import ma.aquaops.dashboard.service.DashboardOverview.SourceStatus;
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
        sources.put("assets", status(zones.isOk() && sensors.isOk() ? null
                : Objects.requireNonNullElse(zones.error(), sensors.error())));
        sources.put("incidents", status(incidents.error()));
        sources.put("detection", status(anomalies.error()));
        sources.put("telemetry", status(latest.error()));

        return new DashboardOverview(now, f, kpis, incidentSection, anomalySection, zoneStates, sources);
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
