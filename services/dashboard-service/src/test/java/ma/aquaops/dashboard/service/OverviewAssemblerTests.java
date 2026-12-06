package ma.aquaops.dashboard.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import ma.aquaops.dashboard.client.Downstream;
import ma.aquaops.dashboard.service.DashboardOverview.ZoneStatus;
import org.junit.jupiter.api.Test;

/**
 * T-10 : KPI et etats calcules sur un jeu de donnees CONNU, sans reseau.
 *
 * 3 zones : 1 Nord, 2 Centre, 3 Sud.
 * Capteurs : 11 pression (zone 1), 12 debit (zone 1), 21 pression (zone 2), 22 pompe (zone 2), 31 niveau (zone 3).
 * Dernieres mesures (maintenant = 12:00:00, silence apres 60 s) :
 *   11 = 2.1 bar a 11:59:50, 12 = 40 m3/h a 11:59:30, 21 = 3.0 bar a 11:58:00 (trop vieille), 22 = FAULT a 11:59:55,
 *   31 : aucune mesure.
 * Incidents : zone 1 = 2 ouverts dont 1 critique ; zone 2 = 1 ouvert non critique ; temps moyen 3600 s.
 * Anomalies : zone 2 = 1 ouverte (HIGH, pompe) ; capteur 12 a une anomalie SENSOR_SILENT ouverte.
 */
class OverviewAssemblerTests {

    static final Instant NOW = Instant.parse("2026-12-05T12:00:00Z");
    static final DashboardFilter ALL = new DashboardFilter(null, null, null, NOW.minusSeconds(86_400), NOW);

    static final List<Downstream.Zone> ZONES = List.of(
            new Downstream.Zone(1, "Nord"), new Downstream.Zone(2, "Centre"), new Downstream.Zone(3, "Sud"));
    static final List<Downstream.Sensor> SENSORS = List.of(
            new Downstream.Sensor(11, "P-N1", "PRESSURE", 1), new Downstream.Sensor(12, "F-N1", "FLOW", 1),
            new Downstream.Sensor(21, "P-C1", "PRESSURE", 2), new Downstream.Sensor(22, "PMP-C1", "PUMP_STATE", 2),
            new Downstream.Sensor(31, "L-S1", "LEVEL", 3));
    static final List<Downstream.LatestReading> LATEST = List.of(
            new Downstream.LatestReading(11, 1, "PRESSURE", 2.1, "bar", null, NOW.minusSeconds(10)),
            new Downstream.LatestReading(12, 1, "FLOW", 40.0, "m3/h", null, NOW.minusSeconds(30)),
            new Downstream.LatestReading(21, 2, "PRESSURE", 3.0, "bar", null, NOW.minusSeconds(120)),
            new Downstream.LatestReading(22, 2, "PUMP_STATE", null, null, "FAULT", NOW.minusSeconds(5)));
    static final Downstream.IncidentStats INCIDENTS = new Downstream.IncidentStats(5, 3, 1, 2, 2, 3600L,
            Map.of("OPEN", 2L, "ASSIGNED", 1L, "RESOLVED", 1L, "CLOSED", 1L),
            Map.of("CRITICAL", 2L, "HIGH", 1L, "MEDIUM", 1L, "LOW", 1L),
            List.of(new Downstream.ZoneCount(1, 3, 2, 1), new Downstream.ZoneCount(2, 2, 1, 0)),
            List.of(new Downstream.DayCount(LocalDate.of(2026, 12, 5), 5)),
            List.of(new Downstream.RecentIncident(9, 1, "11", "LEAK_SUSPECTED", "CRITICAL", "OPEN", null,
                    NOW.minusSeconds(600))));
    static final Downstream.AnomalyStats ANOMALIES = new Downstream.AnomalyStats(4, 2, 2,
            Map.of("PUMP_FAULT", 2L, "SENSOR_SILENT", 2L), Map.of("HIGH", 2L, "MEDIUM", 2L),
            Map.of("OPEN", 2L, "RESOLVED", 2L),
            List.of(new Downstream.ZoneCount(1, 2, 1, 0), new Downstream.ZoneCount(2, 2, 1, 1)),
            List.of(new Downstream.DayCount(LocalDate.of(2026, 12, 5), 4)), List.of(12L));

    private static DashboardOverview all() {
        return OverviewAssembler.assemble(ALL, NOW, 60, Fetched.ok(ZONES), Fetched.ok(SENSORS),
                Fetched.ok(INCIDENTS), Fetched.ok(ANOMALIES), Fetched.ok(LATEST));
    }

    @Test
    void kpiExacts() {
        DashboardOverview.Kpis k = all().kpis();
        assertEquals(3L, k.openIncidents());
        assertEquals(1L, k.criticalIncidents());
        assertEquals(2L, k.unassignedIncidents());
        assertEquals(3600L, k.meanResolutionSeconds());
        assertEquals(2L, k.openAnomalies());
        assertEquals(5, k.totalSensors());
        assertEquals(2, k.activeSensors());   // 11 et 22
        assertEquals(3, k.silentSensors());   // 12 (anomalie), 21 (mesure trop vieille), 31 (aucune mesure)
        assertEquals(Map.of("NORMAL", 0, "ALERTE", 1, "CRITIQUE", 2), k.zonesByState());
    }

    @Test
    void etatEtValeursDesZones() {
        List<ZoneStatus> zones = all().zones();
        assertEquals(List.of("CRITIQUE", "CRITIQUE", "ALERTE"), zones.stream().map(ZoneStatus::state).toList());

        ZoneStatus nord = zones.get(0); // incident critique ouvert
        assertEquals(2, nord.openIncidents());
        assertEquals(1, nord.openAnomalies());
        assertEquals(2.1, nord.pressureBar());
        assertEquals(40.0, nord.flowM3h());
        assertNull(nord.levelM());
        assertEquals(NOW.minusSeconds(10), nord.updatedAt());

        ZoneStatus centre = zones.get(1); // anomalie HIGH ouverte
        assertEquals("FAULT", centre.pumpState());
        assertEquals(1, centre.sensorsActive());
        assertEquals(1, centre.sensorsSilent());

        ZoneStatus sud = zones.get(2); // seulement un capteur silencieux
        assertEquals(0, sud.openIncidents());
        assertEquals(1, sud.sensorsSilent());
        assertNull(sud.updatedAt());
    }

    @Test
    void zoneSansEvenementNiSilenceEstNormale() {
        List<Downstream.LatestReading> latest = List.of(
                new Downstream.LatestReading(31, 3, "LEVEL", 2.4, "m", null, NOW.minusSeconds(1)));
        DashboardOverview o = OverviewAssembler.assemble(new DashboardFilter(3L, null, null, ALL.from(), NOW), NOW, 60,
                Fetched.ok(ZONES), Fetched.ok(SENSORS), Fetched.ok(INCIDENTS), Fetched.ok(ANOMALIES),
                Fetched.ok(latest));
        assertEquals(1, o.zones().size());
        assertEquals("NORMAL", o.zones().get(0).state());
        assertEquals(2.4, o.zones().get(0).levelM());
        assertEquals(1, o.kpis().totalSensors()); // filtre de zone applique aux capteurs
        assertEquals(1, o.kpis().activeSensors());
    }

    @Test
    void uneSourceEnPanneDonneDesValeursNullesEtUnEtatDown() {
        DashboardOverview o = OverviewAssembler.assemble(ALL, NOW, 60, Fetched.ok(ZONES), Fetched.ok(SENSORS),
                Fetched.failed("HTTP 503"), Fetched.ok(ANOMALIES), Fetched.failed("indisponible"));

        assertNull(o.kpis().openIncidents());
        assertNull(o.kpis().meanResolutionSeconds());
        assertNull(o.incidents());
        assertNull(o.kpis().activeSensors());
        assertEquals(2L, o.kpis().openAnomalies());
        assertEquals("DOWN", o.sources().get("incidents").status());
        assertEquals("HTTP 503", o.sources().get("incidents").message());
        assertEquals("DOWN", o.sources().get("telemetry").status());
        assertEquals("UP", o.sources().get("detection").status());
        // Sans telemetrie : seul le capteur 12 (anomalie de silence) est connu comme silencieux
        List<SensorStatus> sensors = OverviewAssembler.sensorStates(ALL, NOW, 60, SENSORS,
                Fetched.failed("indisponible"), Fetched.ok(ANOMALIES));
        assertEquals(List.of("INCONNU", "SILENCIEUX", "INCONNU", "INCONNU", "INCONNU"),
                sensors.stream().map(SensorStatus::state).toList());
    }

    @Test
    void sansIncidentsNiAnomaliesLEtatDesZonesEstInconnu() {
        DashboardOverview o = OverviewAssembler.assemble(ALL, NOW, 60, Fetched.ok(ZONES), Fetched.ok(SENSORS),
                Fetched.failed("x"), Fetched.failed("y"), Fetched.ok(LATEST));
        assertEquals(List.of("INCONNU", "INCONNU", "INCONNU"), o.zones().stream().map(ZoneStatus::state).toList());
        assertEquals(Map.of("NORMAL", 0, "ALERTE", 0, "CRITIQUE", 0, "INCONNU", 3), o.kpis().zonesByState());
    }

    @Test
    void actifsEnPanneDonnentDesListesVides() {
        DashboardOverview o = OverviewAssembler.assemble(ALL, NOW, 60, Fetched.failed("HTTP 401"),
                Fetched.failed("HTTP 401"), Fetched.ok(INCIDENTS), Fetched.ok(ANOMALIES), Fetched.ok(LATEST));
        assertEquals(List.of(), o.zones());
        assertNull(o.kpis().zonesByState());
        assertNull(o.kpis().totalSensors());
        assertEquals("DOWN", o.sources().get("assets").status());
        assertEquals(3L, o.kpis().openIncidents());
    }

    @Test
    void reservoirsRemplissageDepuisLeNiveauMesure() {
        List<Downstream.Sensor> sensors = List.of(new Downstream.Sensor(3, "N1", "LEVEL", 1, "TANK", 1L),
                new Downstream.Sensor(4, "N2", "LEVEL", 2, "TANK", 2L));
        List<Downstream.Tank> tanks = List.of(new Downstream.Tank(1, "R1", 1, 1000.0, 6.0),
                new Downstream.Tank(2, "R2", 2, 3000.0, 4.0), new Downstream.Tank(3, "R3", 1, 500.0, null));
        List<Downstream.LatestReading> latest = List.of(
                new Downstream.LatestReading(3, 1, "LEVEL", 5.0, "m", null, NOW.minusSeconds(5)),
                new Downstream.LatestReading(4, 2, "LEVEL", 5.0, "m", null, NOW.minusSeconds(5)));

        DashboardOverview o = OverviewAssembler.assemble(ALL, NOW, 60, Fetched.ok(ZONES), Fetched.ok(sensors),
                Fetched.ok(INCIDENTS), Fetched.ok(ANOMALIES), Fetched.ok(latest), Fetched.ok(tanks),
                OverviewAssembler.DEFAULT_QUALITY);

        DashboardOverview.Reservoirs r = o.reservoirs();
        assertEquals(3, r.count());
        assertEquals(83.3, r.tanks().get(0).fillPercent());
        assertEquals(833.3, r.tanks().get(0).volumeM3());
        assertEquals(100.0, r.tanks().get(1).fillPercent(), "plafonne a 100 %");
        assertNull(r.tanks().get(2).fillPercent(), "pas de hauteur : remplissage inconnu");
        assertEquals(95.8, r.fillPercent(), "moyenne ponderee par la capacite (1000 et 3000 m3)");
        assertEquals(3833.3, r.storedM3());
        assertEquals(4500.0, r.capacityM3());

        DashboardOverview zone2 = OverviewAssembler.assemble(new DashboardFilter(2L, null, null, ALL.from(), NOW),
                NOW, 60, Fetched.ok(ZONES), Fetched.ok(sensors), Fetched.ok(INCIDENTS), Fetched.ok(ANOMALIES),
                Fetched.ok(latest), Fetched.ok(tanks), OverviewAssembler.DEFAULT_QUALITY);
        assertEquals(1, zone2.reservoirs().count());

        DashboardOverview down = OverviewAssembler.assemble(ALL, NOW, 60, Fetched.ok(ZONES), Fetched.ok(sensors),
                Fetched.ok(INCIDENTS), Fetched.ok(ANOMALIES), Fetched.ok(latest), Fetched.failed("HTTP 503"),
                OverviewAssembler.DEFAULT_QUALITY);
        assertNull(down.reservoirs());
        assertEquals("DOWN", down.sources().get("assets").status());
    }

    @Test
    void qualiteDeLEauMoyenneEtConformite() {
        List<Downstream.LatestReading> latest = List.of(
                new Downstream.LatestReading(8, 1, "PH", 7.2, "pH", null, NOW.minusSeconds(5)),
                new Downstream.LatestReading(9, 1, "TURBIDITY", 0.3, "NTU", null, NOW.minusSeconds(4)),
                new Downstream.LatestReading(10, 1, "CHLORINE", 0.5, "mg/L", null, NOW.minusSeconds(3)),
                new Downstream.LatestReading(19, 2, "TURBIDITY", 0.9, "NTU", null, NOW.minusSeconds(2)));

        DashboardOverview.WaterQuality all = OverviewAssembler.waterQuality(ALL, Fetched.ok(latest),
                OverviewAssembler.DEFAULT_QUALITY);
        assertEquals(7.2, all.ph());
        assertEquals(0.6, all.turbidityNtu());
        assertEquals("NON_CONFORME", all.status());
        assertEquals(List.of("TURBIDITY"), all.outOfRange());
        assertEquals(NOW.minusSeconds(2), all.measuredAt());

        DashboardOverview.WaterQuality zone1 = OverviewAssembler.waterQuality(
                new DashboardFilter(1L, null, null, ALL.from(), NOW), Fetched.ok(latest),
                OverviewAssembler.DEFAULT_QUALITY);
        assertEquals("CONFORME", zone1.status());
        assertEquals(0.5, zone1.chlorineMgL());

        assertNull(OverviewAssembler.waterQuality(ALL, Fetched.ok(LATEST), OverviewAssembler.DEFAULT_QUALITY));
        assertNull(OverviewAssembler.waterQuality(ALL, Fetched.failed("x"), OverviewAssembler.DEFAULT_QUALITY));
    }
}
