package ma.aquaops.assets;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

/** Page Interventions : recherche paginee, filtres et visibilite par role (faux JWT). */
@SpringBootTest
@Transactional
class InterventionSearchTests {

    @Autowired WebApplicationContext wac;
    MockMvc mvc;

    @BeforeEach
    void setup() {
        mvc = MockMvcBuilders.webAppContextSetup(wac).apply(springSecurity()).build();
    }

    private RequestPostProcessor as(String role, String username) {
        return jwt().authorities(new SimpleGrantedAuthority("ROLE_" + role))
                    .jwt(j -> j.claim("preferred_username", username));
    }

    private long create(long incidentId, String team, String technician) throws Exception {
        String body = mvc.perform(post("/api/assets/interventions").with(as("superviseur", "sup1"))
                .contentType(MediaType.APPLICATION_JSON).content("{\"incidentId\":" + incidentId + "}"))
            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        Matcher m = Pattern.compile("\"id\":(\\d+)").matcher(body);
        m.find();
        long id = Long.parseLong(m.group(1));
        if (team != null) {
            String tech = technician == null ? "" : ",\"assignedTo\":\"" + technician + "\"";
            mvc.perform(put("/api/assets/interventions/" + id + "/assign").with(as("superviseur", "sup1"))
                    .contentType(MediaType.APPLICATION_JSON).content("{\"team\":\"" + team + "\"" + tech + "}"))
                .andExpect(status().isOk());
        }
        return id;
    }

    @Test
    void superviseurVoitToutEtPeutFiltrer() throws Exception {
        create(9001, "Equipe Nord", "tech-a");
        create(9002, "Equipe Sud", "tech-b");
        create(9003, null, null);

        mvc.perform(get("/api/assets/interventions/search").param("incidentId", "9001").with(as("superviseur", "sup1")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(1))
            .andExpect(jsonPath("$.content[0].team").value("Equipe Nord"));

        mvc.perform(get("/api/assets/interventions/search").param("team", "sud").with(as("administrateur", "adm")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.content[?(@.incidentId==9002)]").exists());

        mvc.perform(get("/api/assets/interventions/search").param("status", "PLANNED").param("q", "9003")
                .with(as("superviseur", "sup1")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(1));
    }

    @Test
    void filtreSurLeNumeroDInterventionExact() throws Exception {
        long id = create(9050, "Equipe X", "tech-x");
        create(9050, "Equipe Y", "tech-y");
        mvc.perform(get("/api/assets/interventions/search").param("id", String.valueOf(id)).with(as("superviseur", "sup1")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(1))
            .andExpect(jsonPath("$.content[0].id").value((int) id));
    }

    @Test
    void paginationBorneeEtOrdonnee() throws Exception {
        for (int i = 0; i < 3; i++) create(9100, "Equipe P", "tech-p");
        mvc.perform(get("/api/assets/interventions/search").param("incidentId", "9100")
                .param("size", "2").param("page", "0").with(as("superviseur", "sup1")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.content.length()").value(2))
            .andExpect(jsonPath("$.totalElements").value(3))
            .andExpect(jsonPath("$.totalPages").value(2));
        mvc.perform(get("/api/assets/interventions/search").param("incidentId", "9100")
                .param("size", "2").param("page", "1").with(as("superviseur", "sup1")))
            .andExpect(jsonPath("$.content.length()").value(1));
    }

    @Test
    void technicienNeVoitQueSesInterventionsMemeAvecUnFiltreContraire() throws Exception {
        create(9200, "Equipe A", "tech-a");
        create(9200, "Equipe B", "tech-b");

        mvc.perform(get("/api/assets/interventions/search").param("incidentId", "9200").with(as("technicien", "tech-a")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(1))
            .andExpect(jsonPath("$.content[0].assignedTo").value("tech-a"));

        // Tenter de voir celles d'un autre : le serveur impose le filtre sur son propre nom.
        mvc.perform(get("/api/assets/interventions/search").param("incidentId", "9200")
                .param("assignedTo", "tech-b").with(as("technicien", "tech-a")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(1))
            .andExpect(jsonPath("$.content[0].assignedTo").value("tech-a"));
    }

    @Test
    void technicienNePeutLireLesMissionsAutruiParIncidentOuId() throws Exception {
        long mine = create(9250, "Equipe A", "tech-a");
        long other = create(9250, "Equipe B", "tech-b");
        mvc.perform(get("/api/assets/interventions").param("incidentId", "9250").with(as("technicien", "tech-a")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
            .andExpect(jsonPath("$[0].id").value((int) mine));
        mvc.perform(get("/api/assets/interventions/" + other).with(as("technicien", "tech-a")))
            .andExpect(status().isNotFound());
        mvc.perform(get("/api/assets/interventions/" + mine).with(as("technicien", "tech-a")))
            .andExpect(status().isOk());
    }

    @Test
    void operateurRefuse403EtSansJeton401() throws Exception {
        mvc.perform(get("/api/assets/interventions/search").with(as("operateur", "op1")))
            .andExpect(status().isForbidden());
        mvc.perform(get("/api/assets/interventions/search"))
            .andExpect(status().isUnauthorized());
    }

    @Test
    void periodeIncoherenteRefusee() throws Exception {
        mvc.perform(get("/api/assets/interventions/search")
                .param("from", "2027-02-01T00:00:00Z").param("to", "2027-01-01T00:00:00Z")
                .with(as("superviseur", "sup1")))
            .andExpect(status().isBadRequest());
    }
}
