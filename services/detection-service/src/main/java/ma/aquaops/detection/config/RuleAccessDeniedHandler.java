package ma.aquaops.detection.config;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Clock;
import java.util.List;
import ma.aquaops.detection.ruleadmin.RuleAuditEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.stereotype.Component;

/**
 * Reponse 403 de la chaine de securite. Un refus sur l'API des regles est trace : journal applicatif et evenement
 * d'audit RULE_ACCESS_DENIED (qui, quelle action, quand), repris par le journal d'audit central.
 */
@Component
public class RuleAccessDeniedHandler implements AccessDeniedHandler {

    private static final Logger log = LoggerFactory.getLogger(RuleAccessDeniedHandler.class);

    private final ApplicationEventPublisher events;
    private final Clock clock;

    public RuleAccessDeniedHandler(ApplicationEventPublisher events, Clock clock) {
        this.events = events;
        this.clock = clock;
    }

    @Override
    public void handle(HttpServletRequest request, HttpServletResponse response, AccessDeniedException ex)
            throws IOException {
        String path = request.getRequestURI();
        if (path != null && path.startsWith("/api/detection/") && path.contains("/rules")) {
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            String actor = "anonyme";
            if (auth instanceof JwtAuthenticationToken token) {
                String name = token.getToken().getClaimAsString("preferred_username");
                actor = name != null && !name.isBlank() ? name : auth.getName();
            } else if (auth != null && auth.getName() != null) {
                actor = auth.getName();
            }
            String detail = "acces refuse : " + request.getMethod() + " " + path;
            log.warn("Regles de detection : {} par {}", detail, actor);
            events.publishEvent(new RuleAuditEvent(RuleAuditEvent.VERSION, "RULE_ACCESS_DENIED", null, null, null, null,
                    actor, null, null, List.of(), detail, clock.instant()));
        }
        response.setStatus(HttpServletResponse.SC_FORBIDDEN);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.getWriter().write("{\"message\":\"Acces refuse.\"}");
    }
}
