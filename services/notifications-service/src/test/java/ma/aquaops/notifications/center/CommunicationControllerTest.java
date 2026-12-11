package ma.aquaops.notifications.center;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CommunicationControllerTest {
    private HttpServer server;
    private NotificationCenterService service;
    private CommunicationController controller;
    private JwtAuthenticationToken auth;
    private final Viewer sender = new Viewer("sub-op", "op1", Set.of("operateur"));
    private final CommunicationController.Contact target = new CommunicationController.Contact("sub-sup", "sup1", "", "", List.of("superviseur"));

    @BeforeEach void setup() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/assets/users/contacts", exchange -> {
            if (!"Bearer test-token".equals(exchange.getRequestHeaders().getFirst("Authorization"))) {
                exchange.sendResponseHeaders(403, -1); exchange.close(); return;
            }
            byte[] data = """
                [{"id":"sub-sup","username":"sup1","roles":["superviseur"]},
                 {"id":"sub-tech","username":"tech1","roles":["technicien"]}]
                """.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, data.length);
            try (var out = exchange.getResponseBody()) { out.write(data); }
        });
        server.createContext("/api/incidents/42", exchange -> {
            byte[] data = "{\"id\":42,\"zoneId\":3,\"assignee\":\"other-tech\"}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, data.length);
            try (var out = exchange.getResponseBody()) { out.write(data); }
        });
        server.start();
        String base = "http://127.0.0.1:" + server.getAddress().getPort();
        service = mock(NotificationCenterService.class);
        controller = new CommunicationController(service, JsonMapper.builder().build(), base, base);
        auth = new JwtAuthenticationToken(new Jwt("test-token", Instant.now(), Instant.now().plusSeconds(60),
            Map.of("alg","none"), Map.of("sub","sub-op", "preferred_username","op1")), List.of(new SimpleGrantedAuthority("ROLE_operateur")));
    }
    @AfterEach void stop() { if (server != null) server.stop(0); }

    @Test void messageIndividuelLieAIncident() {
        var request = new CommunicationController.Message("sub-sup", null, "Info", "Pression basse", "HIGH", 42);
        when(service.sendManual(sender, List.of(target), request, 3)).thenReturn(1);
        assertEquals(Map.of("sent",1), controller.send(request, auth));
        verify(service).sendManual(sender, List.of(target), request, 3);
    }
    @Test void groupeResolueCoteServeur() {
        var request = new CommunicationController.Message(null, "superviseur", "Info", "Relève", "LOW", null);
        when(service.sendManual(sender, List.of(target), request, null)).thenReturn(1);
        assertEquals(Map.of("sent",1), controller.send(request, auth));
        verify(service).sendManual(sender, List.of(target), request, null);
    }
    @Test void destinataireInconnuOuTechnicienNonAffecteRefuse() {
        for (String id : List.of("inconnu", "sub-tech")) {
            var request = new CommunicationController.Message(id, null, "Info", "Pression basse", "HIGH", 42);
            assertEquals(400, assertThrows(ResponseStatusException.class, () -> controller.send(request, auth)).getStatusCode().value());
        }
        verifyNoInteractions(service);
    }
}
