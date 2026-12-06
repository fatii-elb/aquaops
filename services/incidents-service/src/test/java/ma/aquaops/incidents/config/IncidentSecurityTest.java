package ma.aquaops.incidents.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

/** Droits sur /api/incidents : sans jeton 401, quatre roles 200, role inconnu 403, autres chemins refuses. */
@SpringJUnitWebConfig(IncidentSecurityTest.TestConfig.class)
class IncidentSecurityTest {

    private static final String[] ROLES = {"operateur", "superviseur", "technicien", "administrateur"};

    @Configuration
    @EnableWebMvc
    @EnableWebSecurity
    @Import(SecurityConfig.class)
    static class TestConfig {
        @Bean
        JwtDecoder jwtDecoder() {
            return token -> { throw new BadJwtException("test"); };
        }

        @Bean
        StubController stubController() {
            return new StubController();
        }
    }

    @RestController
    @RequestMapping("/api/incidents")
    static class StubController {
        @GetMapping
        String list() {
            return "[]";
        }

        @PutMapping("/{id}")
        String update(@PathVariable long id) {
            return "ok";
        }
    }

    @Autowired WebApplicationContext wac;
    MockMvc mvc;

    @BeforeEach
    void setup() {
        mvc = MockMvcBuilders.webAppContextSetup(wac).apply(springSecurity()).build();
    }

    private RequestPostProcessor role(String r) {
        return jwt().authorities(new SimpleGrantedAuthority("ROLE_" + r));
    }

    @Test
    void sansJetonLaListeEstRefusee() throws Exception {
        mvc.perform(get("/api/incidents")).andExpect(status().isUnauthorized());
    }

    @Test
    void sansJetonLaModificationEstRefusee() throws Exception {
        mvc.perform(put("/api/incidents/1")).andExpect(status().isUnauthorized());
    }

    @Test
    void lesQuatreRolesPeuventLireEtModifier() throws Exception {
        for (String r : ROLES) {
            mvc.perform(get("/api/incidents").with(role(r))).andExpect(status().isOk());
            mvc.perform(get("/api/incidents").param("status", "OPEN").with(role(r))).andExpect(status().isOk());
            mvc.perform(put("/api/incidents/1").with(role(r))).andExpect(status().isOk());
        }
    }

    @Test
    void unRoleInconnuEstRefuse() throws Exception {
        mvc.perform(get("/api/incidents").with(role("stagiaire"))).andExpect(status().isForbidden());
        mvc.perform(put("/api/incidents/1").with(role("stagiaire"))).andExpect(status().isForbidden());
    }

    @Test
    void lesAutresCheminsSontRefuses() throws Exception {
        mvc.perform(get("/api/autre").with(role("administrateur"))).andExpect(status().isForbidden());
    }

    @Test
    void laSondeDeSanteResteAccessibleSansJeton() throws Exception {
        // pas de 401 ni 403 : la requete passe la securite (404 ici car le test n'a pas d'actuator)
        mvc.perform(get("/actuator/health/liveness")).andExpect(status().isNotFound());
    }

    @Test
    void leConvertisseurTransformeLesRolesKeycloak() {
        Jwt jwt = Jwt.withTokenValue("t").header("alg", "none")
            .claim("realm_access", Map.of("roles", List.of("operateur", "superviseur")))
            .build();
        assertThat(new KeycloakRoleConverter().convert(jwt))
            .extracting(GrantedAuthority::getAuthority)
            .containsExactly("ROLE_operateur", "ROLE_superviseur");
    }
}
