package ma.aquaops.assets.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

@SpringBootTest
@Transactional
class SecurityRolesTests {

    @Autowired WebApplicationContext wac;
    MockMvc mvc;

    @BeforeEach
    void setup() {
        mvc = MockMvcBuilders.webAppContextSetup(wac).apply(springSecurity()).build();
    }

    private RequestPostProcessor role(String r) {
        return jwt().authorities(new SimpleGrantedAuthority("ROLE_" + r));
    }

    private static final String ZONE = "{\"name\":\"Zone test\"}";

    @Autowired ma.aquaops.assets.repository.MissionNoticeRepository missionNotices;
    @Autowired tools.jackson.databind.json.JsonMapper json;

    @Test
    void geolocalisationAdminUniquementEtConserveeParModification() throws Exception {
        String created = mvc.perform(post("/api/assets/zones").with(role("administrateur"))
            .contentType(MediaType.APPLICATION_JSON).content(ZONE)).andExpect(status().isCreated())
            .andReturn().getResponse().getContentAsString();
        long id=json.readTree(created).path("id").asLong();
        String location="{\"latitude\":31.63,\"longitude\":-8.01}";
        String path="/api/assets/zones/"+id;
        for(String r:List.of("superviseur","operateur","technicien"))
            mvc.perform(put(path+"/location").with(role(r)).contentType(MediaType.APPLICATION_JSON).content(location)).andExpect(status().isForbidden());
        mvc.perform(put(path+"/location").with(role("administrateur")).contentType(MediaType.APPLICATION_JSON).content("{\"latitude\":91,\"longitude\":0}")).andExpect(status().isBadRequest());
        mvc.perform(put(path+"/location").with(role("administrateur")).contentType(MediaType.APPLICATION_JSON).content(location)).andExpect(status().isOk());
        mvc.perform(put(path).with(role("superviseur")).contentType(MediaType.APPLICATION_JSON).content(ZONE)).andExpect(status().isOk());
        String result=mvc.perform(get(path).with(role("technicien"))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertEquals(31.63,json.readTree(result).path("latitude").asDouble());
        assertEquals(-8.01,json.readTree(result).path("longitude").asDouble());
    }

    @Test
    void affectationMissionInscritUnSeulEvenementPersistant() throws Exception {
        String created=mvc.perform(post("/api/assets/interventions").with(role("superviseur"))
            .contentType(MediaType.APPLICATION_JSON).content("{\"incidentId\":7654321}"))
            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        long id=json.readTree(created).path("id").asLong();
        String path="/api/assets/interventions/"+id+"/assign";
        String request="{\"team\":\"Maintenance\",\"assignedTo\":\"tech-c08\"}";
        long before=missionNotices.count();
        for(int i=0;i<2;i++) mvc.perform(put(path).with(role("superviseur")).contentType(MediaType.APPLICATION_JSON).content(request)).andExpect(status().isOk());
        assertEquals(before+1,missionNotices.count());
        var event=missionNotices.findAll().stream().map(row->json.readTree(row.payload))
            .filter(row->row.path("interventionId").asLong()==id).findFirst().orElseThrow();
        assertEquals("tech-c08",event.path("assignedTo").asString());
        assertEquals("INTERVENTION_ASSIGNED",event.path("eventType").asString());
    }

    @Test
    void sansJetonRenvoie401() throws Exception {
        mvc.perform(get("/api/assets/zones")).andExpect(status().isUnauthorized());
    }

    @Test
    void healthResteOuvert() throws Exception {
        mvc.perform(get("/actuator/health")).andExpect(status().isOk());
    }

    @Test
    void lecturePermisePourLesQuatreRoles() throws Exception {
        for (String r : List.of("operateur", "superviseur", "technicien", "administrateur")) {
            mvc.perform(get("/api/assets/zones").with(role(r))).andExpect(status().isOk());
        }
    }

    @Test
    void ecritureInterditePourOperateurEtTechnicien403() throws Exception {
        for (String r : List.of("operateur", "technicien")) {
            mvc.perform(post("/api/assets/zones").with(role(r))
                    .contentType(MediaType.APPLICATION_JSON).content(ZONE))
                .andExpect(status().isForbidden());
            mvc.perform(put("/api/assets/zones/1").with(role(r))
                    .contentType(MediaType.APPLICATION_JSON).content(ZONE))
                .andExpect(status().isForbidden());
            mvc.perform(delete("/api/assets/zones/1").with(role(r)))
                .andExpect(status().isForbidden());
        }
    }

    @Test
    void ecriturePermisePourAdministrateurEtSuperviseur() throws Exception {
        for (String r : List.of("administrateur", "superviseur")) {
            mvc.perform(post("/api/assets/zones").with(role(r))
                    .contentType(MediaType.APPLICATION_JSON).content(ZONE))
                .andExpect(status().isCreated());
        }
    }

    @Test
    void gestionIdentitesReserveeAdministrateur() throws Exception {
        mvc.perform(get("/api/assets/users")).andExpect(status().isUnauthorized());
        for (String r : List.of("operateur", "superviseur", "technicien")) {
            mvc.perform(get("/api/assets/users").with(role(r))).andExpect(status().isForbidden());
            mvc.perform(post("/api/assets/users").with(role(r)).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isForbidden());
            mvc.perform(put("/api/assets/users/u1/role").with(role(r)).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isForbidden());
        }
    }

    @Test
    void annuaireEtMissionRefusesAuxProfilsNonHabilites() throws Exception {
        mvc.perform(get("/api/assets/users/technicians")).andExpect(status().isUnauthorized());
        for (String role : List.of("operateur", "technicien")) {
            mvc.perform(get("/api/assets/users/technicians").with(role(role))).andExpect(status().isForbidden());
            mvc.perform(put("/api/assets/interventions/incident/1/mission").with(role(role))
                .contentType(MediaType.APPLICATION_JSON).content("{\"technician\":\"tech1\"}"))
                .andExpect(status().isForbidden());
        }
    }

    @Test
    void convertisseurLitLesRolesKeycloak() {
        Jwt jwt = new Jwt("token", Instant.now(), Instant.now().plusSeconds(60),
            Map.of("alg", "none"),
            Map.of("sub", "u1", "realm_access", Map.of("roles", List.of("technicien", "operateur"))));
        List<String> noms = new KeycloakRoleConverter().convert(jwt).stream()
            .map(GrantedAuthority::getAuthority).toList();
        assertEquals(2, noms.size());
        assertTrue(noms.contains("ROLE_technicien"));
        assertTrue(noms.contains("ROLE_operateur"));
    }

    @Test
    void convertisseurSansRolesRenvoieVide() {
        Jwt jwt = new Jwt("token", Instant.now(), Instant.now().plusSeconds(60),
            Map.of("alg", "none"), Map.of("sub", "u1"));
        assertTrue(new KeycloakRoleConverter().convert(jwt).isEmpty());
    }
}
