package ma.aquaops.notifications.center;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.json.JsonMapper;

/** Flux SSE : ticket obligatoire et a usage unique, reprise par Last-Event-ID, filtrage par utilisateur. */
@SpringBootTest(properties = "spring.kafka.listener.auto-startup=false")
class NotificationStreamTests {

    private static final String URL = "/api/notifications";

    @Autowired WebApplicationContext wac;
    @Autowired NotificationRepository repository;
    @Autowired NotificationCenterService service;
    @Autowired NotificationStreamHub hub;
    @MockitoBean JavaMailSender mailSender;
    private final JsonMapper json = JsonMapper.builder().build();
    MockMvc mvc;

    private static final RequestPostProcessor OPERATEUR = jwt().jwt(j -> j.subject("sub-op").claim("preferred_username", "op1"))
        .authorities(new SimpleGrantedAuthority("ROLE_operateur"));
    private static final RequestPostProcessor TECH2 = jwt().jwt(j -> j.subject("sub-tech2").claim("preferred_username", "tech2"))
        .authorities(new SimpleGrantedAuthority("ROLE_technicien"));

    @BeforeEach
    void setup() {
        mvc = MockMvcBuilders.webAppContextSetup(wac).apply(springSecurity()).build();
        repository.deleteAll();
    }

    private String ticket(RequestPostProcessor user) throws Exception {
        String body = mvc.perform(post(URL + "/stream-ticket").with(user))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return json.readTree(body).get("value").asString();
    }

    private NotificationEntity incident(int id, String assignedTo) {
        String body = """
            {"eventVersion":"1","eventType":"INCIDENT_ASSIGNED","incidentId":%d,"zoneId":3,"status":"ASSIGNED",%s"priority":"CRITICAL","occurredAt":"%s"}"""
            .formatted(id, assignedTo == null ? "" : "\"assignedTo\":\"" + assignedTo + "\",", Instant.now());
        return service.ingest(NotificationFactory.fromIncidentEvent(json.readTree(body), body, Instant.now()).orElseThrow()).orElseThrow();
    }

    @Test
    void fluxRefuseSansTicketOuAvecUnTicketDejaUtilise() throws Exception {
        mvc.perform(get(URL + "/subscribe")).andExpect(status().isUnauthorized());
        mvc.perform(get(URL + "/subscribe").param("ticket", "faux")).andExpect(status().isUnauthorized());
        String t = ticket(OPERATEUR);
        mvc.perform(get(URL + "/subscribe").param("ticket", t)).andExpect(request().asyncStarted());
        mvc.perform(get(URL + "/subscribe").param("ticket", t)).andExpect(status().isUnauthorized());
    }

    @Test
    void notificationPousseeEnDirectAuxSeulsUtilisateursAutorises() throws Exception {
        MvcResult op = mvc.perform(get(URL + "/subscribe").param("ticket", ticket(OPERATEUR))).andExpect(request().asyncStarted()).andReturn();
        MvcResult tech = mvc.perform(get(URL + "/subscribe").param("ticket", ticket(TECH2))).andExpect(request().asyncStarted()).andReturn();

        NotificationEntity n = incident(501, "tech1");

        String opStream = op.getResponse().getContentAsString();
        assertThat(opStream).contains("id:" + n.id).contains("event:notification").contains("\"incidentId\":501");
        assertThat(tech.getResponse().getContentAsString()).doesNotContain("\"incidentId\":501");
    }

    @Test
    void repriseApresDeconnexionParLastEventId() throws Exception {
        NotificationEntity first = incident(601, null);
        NotificationEntity second = incident(602, null);
        NotificationEntity third = incident(603, null);

        MvcResult byHeader = mvc.perform(get(URL + "/subscribe").param("ticket", ticket(OPERATEUR))
            .header("Last-Event-ID", String.valueOf(first.id))).andReturn();
        String stream = byHeader.getResponse().getContentAsString();
        assertThat(stream).doesNotContain("\"incidentId\":601").contains("\"incidentId\":602").contains("\"incidentId\":603");
        assertThat(stream.indexOf("id:" + second.id)).isLessThan(stream.indexOf("id:" + third.id));

        MvcResult byParam = mvc.perform(get(URL + "/subscribe").param("ticket", ticket(OPERATEUR))
            .param("lastEventId", String.valueOf(second.id))).andReturn();
        assertThat(byParam.getResponse().getContentAsString()).doesNotContain("\"incidentId\":602").contains("\"incidentId\":603");
    }

    @Test
    void leBattementGardeLaConnexion() throws Exception {
        MvcResult op = mvc.perform(get(URL + "/subscribe").param("ticket", ticket(OPERATEUR))).andReturn();
        hub.heartbeat();
        assertThat(op.getResponse().getContentAsString()).contains(":keepalive");
    }
}
