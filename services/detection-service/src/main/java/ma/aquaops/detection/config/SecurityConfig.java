package ma.aquaops.detection.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Securite de l'API des anomalies (BE-1) : jeton Keycloak obligatoire, lecture seule pour les quatre roles.
 * Tout le reste est refuse, sauf la sonde de sante. Meme principe que assets-service.
 */
@Configuration
public class SecurityConfig {

    private static final String[] TOUS = {"operateur", "superviseur", "technicien", "administrateur"};
    /** Regles de detection : le technicien n'a aucun acces. */
    private static final String[] LECTURE_REGLES = {"operateur", "superviseur", "administrateur"};
    private static final String[] ECRITURE_REGLES = {"superviseur", "administrateur"};

    @Bean
    SecurityFilterChain filterChain(HttpSecurity http, RuleAccessDeniedHandler accessDeniedHandler) throws Exception {
        JwtAuthenticationConverter jwtConverter = new JwtAuthenticationConverter();
        jwtConverter.setJwtGrantedAuthoritiesConverter(new KeycloakRoleConverter());

        http.csrf(c -> c.disable())
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(a -> a
                .requestMatchers("/actuator/health/**").permitAll()
                .requestMatchers(HttpMethod.GET, "/actuator/prometheus").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/detection/anomalies", "/api/detection/anomalies/**").hasAnyRole(TOUS)
                // Seuils par zone (FR-13) : lecture pour tous, modification reservee a l'administrateur
                .requestMatchers(HttpMethod.GET, "/api/detection/thresholds", "/api/detection/thresholds/**").hasAnyRole(TOUS)
                .requestMatchers(HttpMethod.PUT, "/api/detection/thresholds/**").hasRole("administrateur")
                // Regles de detection (T-05). Les modeles par defaut : administrateur seul (controle dans le service).
                .requestMatchers(HttpMethod.GET, "/api/detection/rules", "/api/detection/rules/**",
                        "/api/detection/zones/*/rules/effective").hasAnyRole(LECTURE_REGLES)
                .requestMatchers(HttpMethod.POST, "/api/detection/rules", "/api/detection/rules/**").hasAnyRole(ECRITURE_REGLES)
                .requestMatchers(HttpMethod.PUT, "/api/detection/rules/**").hasAnyRole(ECRITURE_REGLES)
                .requestMatchers(HttpMethod.PATCH, "/api/detection/rules/**").hasAnyRole(ECRITURE_REGLES)
                .anyRequest().denyAll())
            .exceptionHandling(e -> e.accessDeniedHandler(accessDeniedHandler))
            .oauth2ResourceServer(o -> o.jwt(j -> j.jwtAuthenticationConverter(jwtConverter)));
        return http.build();
    }
}
