package ma.aquaops.dashboard.web;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import ma.aquaops.dashboard.client.Downstream;
import ma.aquaops.dashboard.client.DownstreamClient;
import ma.aquaops.dashboard.service.DashboardFilter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.context.WebApplicationContext;

/** T-10 : droits, validation des filtres, periode par defaut, jeton transmis, pannes partielles et totales. */
@org.springframework.boot.micrometer.metrics.test.autoconfigure.AutoConfigureMetrics
@SpringBootTest
class DashboardApiTests {

    static final Instant NOW = Instant.parse("2026-12-05T12:00:00Z");

    @TestConfiguration
    static class FixedClock {
        @Bean
        @Primary
        Clock testClock() {
            return Clock.fixed(NOW, ZoneOffset.UTC);
        }
    }

    @Autowired WebApplicationContext wac;
    @MockitoBean DownstreamClient client;
    MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(wac).apply(springSecurity()).build();
    }

    private static RequestPostProcessor role(String r) {
        return jwt().jwt(j -> j.tokenValue("jeton-utilisateur")).authorities(new SimpleGrantedAuthority("ROLE_" + r));
    }

    private void toutRepond() {
        when(client.zones(anyString())).thenReturn(List.of(new Downstream.Zone(1, "Nord")));
        when(client.sensors(anyString())).thenReturn(List.of(new Downstream.Sensor(11, "P", "PRESSURE", 1)));
        when(client.latestReadings(any(), anyString())).thenReturn(List.of(
                new Downstream.LatestReading(11, 1, "PRESSURE", 2.0, "bar", null, NOW.minusSeconds(5))));
        when(client.incidentStats(any(), anyString())).thenReturn(new Downstream.IncidentStats(1, 1, 1, 0, 0, null,
                java.util.Map.of(), java.util.Map.of(), List.of(new Downstream.ZoneCount(1, 1, 1, 1)), List.of(),
                List.of()));
        when(client.anomalyStats(any(), anyString())).thenReturn(new Downstream.AnomalyStats(0, 0, 0,
                java.util.Map.of(), java.util.Map.of(), java.util.Map.of(), List.of(), List.of(), List.of()));
    }

    @Test
    void sansJeton401EtRoleInconnu403() throws Exception {
        mvc.perform(get("/api/dashboard/overview")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/dashboard/overview").with(role("visiteur"))).andExpect(status().isForbidden());
        mvc.perform(post("/api/dashboard/overview").with(role("administrateur"))).andExpect(status().isForbidden());
    }

    @Test
    void lesQuatreRolesLisentLeDashboard() throws Exception {
        toutRepond();
        for (String r : List.of("operateur", "superviseur", "technicien", "administrateur")) {
            mvc.perform(get("/api/dashboard/overview").with(role(r)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.kpis.openIncidents").value(1))
                    .andExpect(jsonPath("$.zones[0].state").value("CRITIQUE"))
                    .andExpect(jsonPath("$.kpis.activeSensors").value(1));
        }
    }

    @Test
    void periodeParDefautEtJetonTransmis() throws Exception {
        toutRepond();
        mvc.perform(get("/api/dashboard/overview").param("zoneId", "1").param("severity", "critical")
                        .param("type", "LEAK_SUSPECTED").with(role("operateur")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.filters.from").value("2026-12-04T12:00:00Z"))
                .andExpect(jsonPath("$.filters.severity").value("CRITICAL"));
        DashboardFilter expected = new DashboardFilter(1L, "LEAK_SUSPECTED", "CRITICAL",
                Instant.parse("2026-12-04T12:00:00Z"), NOW);
        verify(client).incidentStats(eq(expected), eq("jeton-utilisateur"));
        verify(client).anomalyStats(eq(expected), eq("jeton-utilisateur"));
        verify(client).latestReadings(eq(1L), eq("jeton-utilisateur"));
    }

    @Test
    void filtresInvalides400() throws Exception {
        mvc.perform(get("/api/dashboard/overview").param("severity", "URGENT").with(role("operateur")))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/dashboard/overview").param("type", "x; drop").with(role("operateur")))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/dashboard/overview").param("from", "2026-12-05T00:00:00Z")
                        .param("to", "2026-12-01T00:00:00Z").with(role("operateur")))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/dashboard/overview").param("from", "2026-01-01T00:00:00Z").with(role("operateur")))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/dashboard/series").param("type", "PUMP_STATE").with(role("operateur")))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/dashboard/series").param("type", "FLOW").param("points", "900").with(role("operateur")))
                .andExpect(status().isBadRequest());
    }

    @Test
    void pannePartielleRenvoieLesAutresDonnees() throws Exception {
        toutRepond();
        when(client.incidentStats(any(), anyString())).thenThrow(new ResourceAccessException("timeout"));
        mvc.perform(get("/api/dashboard/overview").with(role("operateur")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sources.incidents.status").value("DOWN"))
                .andExpect(jsonPath("$.sources.incidents.message").value("indisponible"))
                .andExpect(jsonPath("$.kpis.openIncidents").doesNotExist())
                .andExpect(jsonPath("$.sources.telemetry.status").value("UP"));
    }

    @Test
    void panneTotale502() throws Exception {
        when(client.zones(anyString())).thenThrow(new ResourceAccessException("x"));
        when(client.sensors(anyString())).thenThrow(new ResourceAccessException("x"));
        when(client.latestReadings(any(), anyString())).thenThrow(new ResourceAccessException("x"));
        when(client.incidentStats(any(), anyString())).thenThrow(new ResourceAccessException("x"));
        when(client.anomalyStats(any(), anyString())).thenThrow(new ResourceAccessException("x"));
        when(client.series(any(), any(), any(), any(), any(), org.mockito.ArgumentMatchers.anyInt(), anyString()))
                .thenThrow(new ResourceAccessException("x"));
        mvc.perform(get("/api/dashboard/overview").with(role("operateur"))).andExpect(status().isBadGateway());
        mvc.perform(get("/api/dashboard/sensors").with(role("operateur"))).andExpect(status().isBadGateway());
        mvc.perform(get("/api/dashboard/series").param("type", "FLOW").with(role("operateur")))
                .andExpect(status().isBadGateway());
    }

    @Test
    void capteursEtSerie() throws Exception {
        toutRepond();
        when(client.series(eq("PRESSURE"), eq(1L), eq(null), any(), any(), eq(48), anyString()))
                .thenReturn(new Downstream.Series("PRESSURE", 1L, null, NOW.minusSeconds(86_400), NOW, 1800,
                        List.of(new Downstream.Point(NOW.minusSeconds(1800), 2.0, 1.5, 2.5, 30))));
        mvc.perform(get("/api/dashboard/sensors").param("zoneId", "1").with(role("technicien")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].state").value("ACTIF"))
                .andExpect(jsonPath("$[0].value").value(2.0));
        mvc.perform(get("/api/dashboard/series").param("type", "pressure").param("zoneId", "1").param("points", "48")
                        .with(role("operateur")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.stepSeconds").value(1800))
                .andExpect(jsonPath("$.points[0].avg").value(2.0));
    }

    @Test
    void santeEtMetriquesSansJeton() throws Exception {
        mvc.perform(get("/actuator/health/liveness")).andExpect(status().isOk());
        mvc.perform(get("/actuator/prometheus")).andExpect(status().isOk());
    }
}
