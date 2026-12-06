package ma.aquaops.dashboard.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.time.Instant;
import java.util.List;
import ma.aquaops.dashboard.config.DashboardProperties;
import ma.aquaops.dashboard.service.DashboardFilter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/** T-10 : chemins, parametres et jeton transmis aux autres services ; lecture des reponses JSON. */
class DownstreamClientTests {

    private static final Instant FROM = Instant.parse("2026-12-04T12:00:00Z");
    private static final Instant TO = Instant.parse("2026-12-05T12:00:00Z");

    MockRestServiceServer server;
    DownstreamClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        DashboardProperties props = new DashboardProperties(new DashboardProperties.Services(
                "http://incidents", "http://detection", "http://telemetry", "http://assets"), 60, 24, 31, 1000, 1000, null, null);
        client = new DownstreamClient(builder, props);
    }

    @Test
    void statistiquesDesIncidentsAvecFiltresEtJeton() {
        server.expect(requestTo("http://incidents/api/incidents/stats/dashboard?zoneId=2&type=LEAK_SUSPECTED"
                        + "&priority=CRITICAL&from=2026-12-04T12:00:00Z&to=2026-12-05T12:00:00Z"))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header("Authorization", "Bearer jeton-1"))
                .andRespond(withSuccess("""
                        {"total":4,"open":3,"openCritical":1,"unassigned":2,"resolved":2,"meanResolutionSeconds":3600,
                         "byStatus":{"OPEN":1},"byPriority":{"CRITICAL":2},"byZone":[{"zoneId":2,"total":4,"open":3,"openCritical":1}],
                         "byDay":[{"day":"2026-12-05","count":4}],"recent":[],"champFutur":true}""",
                        MediaType.APPLICATION_JSON));

        Downstream.IncidentStats s = client.incidentStats(
                new DashboardFilter(2L, "LEAK_SUSPECTED", "CRITICAL", FROM, TO), "jeton-1");

        assertEquals(3, s.open());
        assertEquals(3600L, s.meanResolutionSeconds());
        assertEquals(java.time.LocalDate.of(2026, 12, 5), s.byDay().get(0).day());
        server.verify();
    }

    @Test
    void statistiquesDesAnomaliesSansFiltreFacultatif() {
        server.expect(requestTo("http://detection/api/detection/anomalies/stats/dashboard"
                        + "?from=2026-12-04T12:00:00Z&to=2026-12-05T12:00:00Z"))
                .andExpect(header("Authorization", "Bearer j"))
                .andRespond(withSuccess("""
                        {"total":1,"open":1,"resolved":0,"byType":{},"bySeverity":{},"byStatus":{},"byZone":[],
                         "byDay":[],"silentSensorIds":[12]}""", MediaType.APPLICATION_JSON));

        assertEquals(List.of(12L), client.anomalyStats(new DashboardFilter(null, null, null, FROM, TO), "j")
                .silentSensorIds());
        server.verify();
    }

    @Test
    void actifsEtTelemetrie() {
        server.expect(requestTo("http://assets/api/assets/zones"))
                .andRespond(withSuccess("[{\"id\":1,\"name\":\"Nord\",\"description\":null}]", MediaType.APPLICATION_JSON));
        server.expect(requestTo("http://assets/api/assets/sensors"))
                .andRespond(withSuccess("[{\"id\":11,\"name\":\"P\",\"type\":\"PRESSURE\",\"zoneId\":1,"
                        + "\"assetType\":\"PIPE\",\"assetId\":3}]", MediaType.APPLICATION_JSON));
        server.expect(requestTo("http://telemetry/api/telemetry/stats/latest?zoneId=1"))
                .andRespond(withSuccess("[{\"sensorId\":11,\"zoneId\":1,\"type\":\"PRESSURE\",\"value\":2.5,"
                        + "\"unit\":\"bar\",\"pumpState\":null,\"measuredAt\":\"2026-12-05T11:59:59Z\"}]",
                        MediaType.APPLICATION_JSON));
        server.expect(requestTo("http://telemetry/api/telemetry/stats/series?type=FLOW&zoneId=1"
                        + "&from=2026-12-04T12:00:00Z&to=2026-12-05T12:00:00Z&points=24"))
                .andRespond(withSuccess("{\"type\":\"FLOW\",\"zoneId\":1,\"stepSeconds\":3600,\"points\":"
                        + "[{\"t\":\"2026-12-04T12:00:00Z\",\"avg\":40.5,\"min\":39,\"max\":42,\"count\":360}]}",
                        MediaType.APPLICATION_JSON));

        assertEquals("Nord", client.zones("j").get(0).name());
        assertEquals(1, client.sensors("j").get(0).zoneId());
        assertEquals(2.5, client.latestReadings(1L, "j").get(0).value());
        assertEquals(40.5, client.series("FLOW", 1L, null, FROM, TO, 24, "j").points().get(0).avg());
        server.verify();
    }

    @Test
    void reservoirsEtCapteursAvecLeurEquipement() {
        server.expect(requestTo("http://assets/api/assets/tanks"))
                .andRespond(withSuccess("""
                        [{"id":1,"name":"R1","zoneId":1,"capacityM3":1000.0,"heightM":6.0}]""",
                        MediaType.APPLICATION_JSON));
        server.expect(requestTo("http://assets/api/assets/sensors"))
                .andRespond(withSuccess("""
                        [{"id":3,"name":"N","type":"LEVEL","zoneId":1,"assetType":"TANK","assetId":1}]""",
                        MediaType.APPLICATION_JSON));

        assertEquals(6.0, client.tanks("t").get(0).heightM());
        Downstream.Sensor s = client.sensors("t").get(0);
        assertEquals("TANK", s.assetType());
        assertEquals(1L, s.assetId());
        server.verify();
    }
}
