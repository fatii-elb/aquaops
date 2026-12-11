package ma.aquaops.notifications.center;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

/**
 * API du centre de notifications : droits, filtres, pagination, tri, etat de lecture par utilisateur, resume.
 * Jeu connu (6 notifications) ; les listeners Kafka ne demarrent pas.
 */
@SpringBootTest(properties = "spring.kafka.listener.auto-startup=false")
@Transactional
class NotificationApiTests {

    private static final String URL = "/api/notifications";
    private static final Instant T0 = Instant.parse("2026-11-09T10:00:00Z");

    @Autowired WebApplicationContext wac;
    @Autowired NotificationRepository repository;
    @Autowired NotificationCenterService center;
    @MockitoBean JavaMailSender mailSender;
    MockMvc mvc;
    long critique42;
    long anomalieZone3;

    @BeforeEach
    void setup() {
        mvc = MockMvcBuilders.webAppContextSetup(wac).apply(springSecurity()).build();
        repository.deleteAll();
        // n1 critique zone 3, n2 affectation a tech1, n3 resolution (technicien repris), n4 anomalie zone 3 sans criticite,
        // n5 incident zone 5 eleve, n6 cloture zone 5
        critique42 = save("INCIDENT_CREATED", "INCIDENT", "CRITICAL", "Nouvel incident #42", "Incident #42 ouvert dans la zone 3.", 3, 42, null, 0).id;
        save("INCIDENT_ASSIGNED", "INCIDENT", null, "Incident #42 affecté", "Incident #42 a été affecté à tech1.", 3, 42, "tech1", 60);
        save("INCIDENT_RESOLVED", "INCIDENT", null, "Incident #42 résolu", "Incident #42 a été résolu.", 3, 42, "tech1", 120);
        anomalieZone3 = save("ANOMALY_DETECTED", "ANOMALY", null, "Anomalie : pompe en défaut", "Pompe en défaut détectée dans la zone 3.", 3, null, null, 180).id;
        save("INCIDENT_CREATED", "INCIDENT", "HIGH", "Nouvel incident #50", "Incident #50 ouvert dans la zone 5.", 5, 50, null, 240);
        save("INCIDENT_CLOSED", "INCIDENT", null, "Incident #50 clos", "Incident #50 a été clos.", 5, 50, null, 300);
    }

    private NotificationEntity save(String type, String category, String severity, String title, String message,
            Integer zone, Integer incident, String assignedTo, long offset) {
        NotificationEntity n = new NotificationEntity();
        n.type = type;
        n.category = category;
        n.severity = severity;
        n.severityRank = NotificationFactory.severityRank(severity);
        n.title = title;
        n.message = message;
        n.source = "ANOMALY".equals(category) ? "anomaly-detected" : "incident-events";
        n.zoneId = zone;
        n.incidentId = incident;
        n.assignedTo = assignedTo;
        n.occurredAt = T0.plusSeconds(offset);
        n.createdAt = n.occurredAt;
        n.dedupKey = type + ":" + incident + ":" + offset;
        n.payload = "{\"eventVersion\":\"1\"}";
        return repository.save(n);
    }

    private static RequestPostProcessor user(String sub, String username, String role) {
        return jwt().jwt(j -> j.subject(sub).claim("preferred_username", username))
            .authorities(new SimpleGrantedAuthority("ROLE_" + role));
    }

    private static final RequestPostProcessor OPERATEUR = user("sub-op", "op1", "operateur");
    private static final RequestPostProcessor SUPERVISEUR = user("sub-sup", "sup1", "superviseur");
    private static final RequestPostProcessor TECH1 = user("sub-tech1", "tech1", "technicien");
    private static final RequestPostProcessor TECH2 = user("sub-tech2", "tech2", "technicien");

    @Test
    void missionVisibleUniquementParLeTechnicienCible() throws Exception {
        NotificationEntity n=save("INTERVENTION_ASSIGNED", "INCIDENT", "MEDIUM", "Nouvelle mission", "Mission test", null, 42, "tech1", 500);
        n.recipientId="sub-tech1"; repository.saveAndFlush(n);
        mvc.perform(get(URL).param("type","INTERVENTION_ASSIGNED").with(TECH1)).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1));
        for (RequestPostProcessor other : List.of(TECH2, OPERATEUR, SUPERVISEUR, user("admin", "admin", "administrateur"))) {
            mvc.perform(get(URL).param("type","INTERVENTION_ASSIGNED").with(other)).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
            mvc.perform(get(URL+"/"+n.id).with(other)).andExpect(status().isNotFound());
        }
        mvc.perform(put(URL+"/"+n.id+"/read").with(TECH1)).andExpect(status().isOk()).andExpect(jsonPath("$.read").value(true));
    }

    /* ---------------- droits ---------------- */

    @Test
    void sansJetonRenvoie401() throws Exception {
        mvc.perform(get(URL)).andExpect(status().isUnauthorized());
        mvc.perform(get(URL + "/summary")).andExpect(status().isUnauthorized());
        mvc.perform(post(URL + "/stream-ticket")).andExpect(status().isUnauthorized());
        mvc.perform(get(URL + "/list")).andExpect(status().isUnauthorized());
    }

    @Test
    void roleInconnuRenvoie403() throws Exception {
        mvc.perform(get(URL).with(user("x", "x", "visiteur"))).andExpect(status().isForbidden());
    }

    @Test
    void lesQuatreRolesLisent() throws Exception {
        for (String role : List.of("operateur", "superviseur", "technicien", "administrateur")) {
            mvc.perform(get(URL).with(user("s-" + role, role, role))).andExpect(status().isOk());
        }
    }

    @Test
    void auditReserveAuSuperviseurEtAdministrateur() throws Exception {
        mvc.perform(get(URL + "/audit").with(OPERATEUR)).andExpect(status().isForbidden());
        mvc.perform(get(URL + "/audit").with(SUPERVISEUR)).andExpect(status().isOk());
    }

    @Test
    void etatDuServicePublic() throws Exception {
        mvc.perform(get(URL + "/status")).andExpect(status().isOk());
    }

    /* ---------------- liste, filtres, pagination, tri ---------------- */

    @Test
    void listeParDefautPlusRecentesDabord() throws Exception {
        mvc.perform(get(URL).with(OPERATEUR))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(6))
            .andExpect(jsonPath("$.content[0].title").value("Incident #50 clos"))
            .andExpect(jsonPath("$.content[5].title").value("Nouvel incident #42"))
            .andExpect(jsonPath("$.content[0].read").value(false))
            .andExpect(jsonPath("$.content[0].payload").doesNotExist());
    }

    @Test
    void paginationEtTriParCriticite() throws Exception {
        mvc.perform(get(URL).param("size", "2").param("page", "1").with(OPERATEUR))
            .andExpect(jsonPath("$.content.length()").value(2))
            .andExpect(jsonPath("$.page").value(1))
            .andExpect(jsonPath("$.totalPages").value(3))
            .andExpect(jsonPath("$.content[0].title").value("Anomalie : pompe en défaut"));
        mvc.perform(get(URL).param("sort", "severity,desc").with(OPERATEUR))
            .andExpect(jsonPath("$.content[0].severity").value("CRITICAL"))
            .andExpect(jsonPath("$.content[1].severity").value("HIGH"));
    }

    @Test
    void filtresCombines() throws Exception {
        mvc.perform(get(URL).param("zoneId", "3").param("category", "INCIDENT").with(OPERATEUR))
            .andExpect(jsonPath("$.totalElements").value(3));
        mvc.perform(get(URL).param("type", "INCIDENT_CREATED").with(OPERATEUR))
            .andExpect(jsonPath("$.totalElements").value(2));
        mvc.perform(get(URL).param("severity", "CRITICAL", "HIGH").with(OPERATEUR))
            .andExpect(jsonPath("$.totalElements").value(2));
        mvc.perform(get(URL).param("severity", "UNKNOWN").param("zoneId", "3").with(OPERATEUR))
            .andExpect(jsonPath("$.totalElements").value(3));
        mvc.perform(get(URL).param("incidentId", "42").with(OPERATEUR))
            .andExpect(jsonPath("$.totalElements").value(3));
        mvc.perform(get(URL).param("from", T0.plusSeconds(60).toString()).param("to", T0.plusSeconds(240).toString()).with(OPERATEUR))
            .andExpect(jsonPath("$.totalElements").value(3));
    }

    @Test
    void rechercheTexteInsensibleALaCasse() throws Exception {
        mvc.perform(get(URL).param("q", "POMPE").with(OPERATEUR))
            .andExpect(jsonPath("$.totalElements").value(1))
            .andExpect(jsonPath("$.content[0].category").value("ANOMALY"));
        // Les caracteres joker sont recherches tels quels
        mvc.perform(get(URL).param("q", "%").with(OPERATEUR)).andExpect(jsonPath("$.totalElements").value(0));
    }

    @Test
    void parametresInvalidesRenvoient400() throws Exception {
        mvc.perform(get(URL).param("type", "INCONNU").with(OPERATEUR)).andExpect(status().isBadRequest());
        mvc.perform(get(URL).param("severity", "ENORME").with(OPERATEUR)).andExpect(status().isBadRequest());
        mvc.perform(get(URL).param("category", "AUTRE").with(OPERATEUR)).andExpect(status().isBadRequest());
        mvc.perform(get(URL).param("from", "hier").with(OPERATEUR)).andExpect(status().isBadRequest());
        mvc.perform(get(URL).param("size", "500").with(OPERATEUR)).andExpect(status().isBadRequest());
        mvc.perform(get(URL).param("from", T0.toString()).param("to", T0.toString()).with(OPERATEUR)).andExpect(status().isBadRequest());
    }

    @Test
    void detailAvecEvenementDorigine() throws Exception {
        mvc.perform(get(URL + "/" + critique42).with(OPERATEUR))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.title").value("Nouvel incident #42"))
            .andExpect(jsonPath("$.payload").value("{\"eventVersion\":\"1\"}"));
        mvc.perform(get(URL + "/999999").with(OPERATEUR)).andExpect(status().isNotFound());
    }

    /* ---------------- visibilite du technicien ---------------- */

    @Test
    void unTechnicienNeVoitQueSesIncidents() throws Exception {
        mvc.perform(get(URL).with(TECH1))
            .andExpect(jsonPath("$.totalElements").value(2))
            .andExpect(jsonPath("$.content[0].assignedTo").value("tech1"));
        mvc.perform(get(URL).with(TECH2)).andExpect(jsonPath("$.totalElements").value(0));
        mvc.perform(get(URL + "/" + critique42).with(TECH2)).andExpect(status().isNotFound());
        mvc.perform(put(URL + "/" + critique42 + "/read").with(TECH2)).andExpect(status().isNotFound());
    }

    @Test
    void messagePriveVisibleSeulementParLeDestinataire() throws Exception {
        Viewer sender = new Viewer("sub-op", "op1", java.util.Set.of("operateur"));
        var target = new CommunicationController.Contact("sub-tech1", "tech1", "", "", List.of("technicien"));
        var request = new CommunicationController.Message("sub-tech1", null, "Info privée", "Message confidentiel", "HIGH", 42);
        org.junit.jupiter.api.Assertions.assertEquals(1, center.sendManual(sender, List.of(target), request, 3));
        long id = repository.findAll().stream().filter(n -> "MANUAL_MESSAGE".equals(n.type)).findFirst().orElseThrow().id;
        var admin = user("sub-admin", "admin", "administrateur");
        var sameName = user("other-sub", "tech1", "technicien");
        for (var unauthorized : List.of(OPERATEUR, SUPERVISEUR, TECH2, admin, sameName)) {
            mvc.perform(get(URL).param("type", "MANUAL_MESSAGE").with(unauthorized)).andExpect(jsonPath("$.totalElements").value(0));
            mvc.perform(get(URL + "/" + id).with(unauthorized)).andExpect(status().isNotFound());
            mvc.perform(put(URL + "/" + id + "/read").with(unauthorized)).andExpect(status().isNotFound());
        }
        mvc.perform(get(URL).param("type", "MANUAL_MESSAGE").with(TECH1)).andExpect(jsonPath("$.totalElements").value(1));
        mvc.perform(get(URL + "/" + id).with(TECH1)).andExpect(status().isOk()).andExpect(jsonPath("$.actor").value("op1"));
        mvc.perform(put(URL + "/" + id + "/read").with(TECH1)).andExpect(status().isOk()).andExpect(jsonPath("$.read").value(true));
        mvc.perform(get(URL + "/messages/sent").with(OPERATEUR)).andExpect(status().isOk()).andExpect(jsonPath("$.content[0].recipient").value("tech1"));
        mvc.perform(get(URL + "/messages/sent").with(admin)).andExpect(status().isOk()).andExpect(jsonPath("$.content.length()").value(0));
        var row = repository.findById(id).orElseThrow();
        org.junit.jupiter.api.Assertions.assertFalse(new Viewer("sub-admin", "admin", java.util.Set.of("administrateur")).canSee(row));
        org.junit.jupiter.api.Assertions.assertTrue(new Viewer("sub-tech1", "tech1", java.util.Set.of("technicien")).canSee(row));
    }

    @Test
    void envoiSansJetonOuHorsRoleRefuse() throws Exception {
        mvc.perform(post(URL + "/messages")).andExpect(status().isUnauthorized());
        mvc.perform(post(URL + "/messages").with(user("x", "x", "visiteur"))).andExpect(status().isForbidden());
        mvc.perform(post(URL + "/messages").with(OPERATEUR).contentType("application/json")
            .content("{\"title\":\"\"}")).andExpect(status().isBadRequest());
    }

    /* ---------------- etat de lecture ---------------- */

    @Test
    void lectureEtNonLecture() throws Exception {
        mvc.perform(put(URL + "/" + critique42 + "/read").with(OPERATEUR))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.read").value(true))
            .andExpect(jsonPath("$.readAt").exists());
        // idempotent
        mvc.perform(put(URL + "/" + critique42 + "/read").with(OPERATEUR)).andExpect(status().isOk());
        mvc.perform(get(URL).param("read", "true").with(OPERATEUR)).andExpect(jsonPath("$.totalElements").value(1));
        mvc.perform(get(URL).param("read", "false").with(OPERATEUR)).andExpect(jsonPath("$.totalElements").value(5));
        mvc.perform(delete(URL + "/" + critique42 + "/read").with(OPERATEUR))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.read").value(false));
        mvc.perform(get(URL).param("read", "true").with(OPERATEUR)).andExpect(jsonPath("$.totalElements").value(0));
    }

    @Test
    void lEtatDeLectureDUnUtilisateurNAffectePasLesAutres() throws Exception {
        mvc.perform(put(URL + "/" + critique42 + "/read").with(OPERATEUR)).andExpect(status().isOk());
        mvc.perform(get(URL + "/" + critique42).with(SUPERVISEUR)).andExpect(jsonPath("$.read").value(false));
        mvc.perform(get(URL + "/summary").with(SUPERVISEUR)).andExpect(jsonPath("$.unread").value(6));
        mvc.perform(get(URL + "/summary").with(OPERATEUR)).andExpect(jsonPath("$.unread").value(5));
    }

    @Test
    void toutMarquerCommeLuAvecOuSansFiltre() throws Exception {
        mvc.perform(post(URL + "/read-all").param("zoneId", "5").with(OPERATEUR))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.updated").value(2));
        mvc.perform(post(URL + "/read-all").with(OPERATEUR)).andExpect(jsonPath("$.updated").value(4));
        mvc.perform(post(URL + "/read-all").with(OPERATEUR)).andExpect(jsonPath("$.updated").value(0));
        mvc.perform(get(URL + "/summary").with(OPERATEUR)).andExpect(jsonPath("$.unread").value(0));
        // Le technicien ne marque que ce qu'il voit
        mvc.perform(post(URL + "/read-all").with(TECH1)).andExpect(jsonPath("$.updated").value(2));
    }

    @Test
    void resumePourLesIndicateurs() throws Exception {
        mvc.perform(put(URL + "/" + anomalieZone3 + "/read").with(OPERATEUR)).andExpect(status().isOk());
        mvc.perform(get(URL + "/summary").with(OPERATEUR))
            .andExpect(jsonPath("$.total").value(6))
            .andExpect(jsonPath("$.unread").value(5))
            .andExpect(jsonPath("$.read").value(1))
            .andExpect(jsonPath("$.critical").value(1))
            .andExpect(jsonPath("$.criticalUnread").value(1));
        mvc.perform(get(URL + "/summary").with(TECH1)).andExpect(jsonPath("$.total").value(2));
    }
}
