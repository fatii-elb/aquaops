package ma.aquaops.notifications.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Securite du service de notifications (T-11) : jeton Keycloak obligatoire.
 * - Notifications : les quatre roles (la visibilite fine est appliquee par le service).
 * - Journal d'audit : superviseur et administrateur (FR-24).
 * - Flux SSE : ouvert au niveau du filtre, mais le controleur exige un ticket a usage unique (sinon 401).
 * - Etat du service, sondes et documentation OpenAPI : publics.
 */
@Configuration
public class SecurityConfig {

    private static final String[] TOUS = {"operateur", "superviseur", "technicien", "administrateur"};

    @Bean
    SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        JwtAuthenticationConverter jwtConverter = new JwtAuthenticationConverter();
        jwtConverter.setJwtGrantedAuthoritiesConverter(new KeycloakRoleConverter());

        http.csrf(c -> c.disable())
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(a -> a
                .requestMatchers("/actuator/health/**").permitAll()
                .requestMatchers(HttpMethod.GET, "/actuator/prometheus").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/notifications/status").permitAll()
                .requestMatchers("/api/notifications/v3/api-docs", "/api/notifications/v3/api-docs/**", "/api/notifications/v3/api-docs.yaml", "/api/notifications/swagger-ui/**",
                    "/api/notifications/swagger-ui.html").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/notifications/subscribe").permitAll()
                .requestMatchers("/api/notifications/audit", "/api/notifications/audit/**").hasAnyRole("superviseur", "administrateur")
                .requestMatchers("/api/notifications", "/api/notifications/**").hasAnyRole(TOUS)
                // Les erreurs (401 du ticket, 400...) sont rendues par /error : elle doit rester accessible.
                .requestMatchers("/error").permitAll()
                .anyRequest().denyAll())
            .oauth2ResourceServer(o -> o.jwt(j -> j.jwtAuthenticationConverter(jwtConverter)));
        return http.build();
    }
}
