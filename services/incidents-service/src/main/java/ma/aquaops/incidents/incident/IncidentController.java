package ma.aquaops.incidents.incident;

import ma.aquaops.incidents.history.IncidentHistoryResponse;
import ma.aquaops.incidents.state.IncidentStatus;
import java.time.Instant;
import java.util.List;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/incidents")
public class IncidentController {

    public record CreateIncidentRequest(Long zoneId, String type, Priority priority, String description,
                                        String actor) {
    }

    public record UpdateIncidentRequest(IncidentStatus status, String assignee, String actor) {
    }

    private final IncidentService service;

    public IncidentController(IncidentService service) {
        this.service = service;
    }

    /**
     * T-13 : liste filtrable. Tous les parametres sont facultatifs ; sans parametre, tous les incidents
     * sont renvoyes (tableau JSON, comme avant). Le total apres filtres est dans l'en-tete X-Total-Count.
     * from / to : dates ISO 8601 (UTC) comparees a createdAt, bornes incluses.
     */
    @GetMapping
    public ResponseEntity<List<Incident>> list(
            @RequestParam(name = "status", required = false) IncidentStatus status,
            @RequestParam(name = "priority", required = false) Priority priority,
            @RequestParam(name = "zoneId", required = false) Long zoneId,
            @RequestParam(name = "assignee", required = false) String assignee,
            @RequestParam(name = "unassigned", required = false) Boolean unassigned,
            @RequestParam(name = "from", required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam(name = "to", required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
            @RequestParam(name = "q", required = false) String q,
            @RequestParam(name = "sort", required = false) String sort,
            @RequestParam(name = "dir", required = false) String dir,
            @RequestParam(name = "page", required = false) Integer page,
            @RequestParam(name = "size", required = false) Integer size) {
        IncidentFilter filter = new IncidentFilter(status, priority, zoneId, assignee, unassigned, from, to, q);
        IncidentService.IncidentPage result = service.search(filter, sort, dir, page, size);
        return ResponseEntity.ok()
                .header("X-Total-Count", String.valueOf(result.total()))
                .body(result.items());
    }

    @GetMapping("/{id}")
    public Incident get(@PathVariable("id") Long id) {
        return service.get(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Incident create(@RequestBody CreateIncidentRequest request) {
        return service.createManual(request.zoneId(), request.type(), request.priority(),
                request.description(), request.actor());
    }

    @PutMapping("/{id}")
    public Incident update(@PathVariable("id") Long id, @RequestBody UpdateIncidentRequest request) {
        return service.update(id, request.status(), request.assignee(), request.actor());
    }

    /** SCRUM-38 : author est fourni par le client et n'est pas authentifie. */
    public record AddCommentRequest(String text, String author) {
    }

    /** SCRUM-38 / FR-16 : commenter un incident. 201, 400 (texte/auteur invalide, incident clos), 404. */
    @PostMapping("/{id}/comments")
    @ResponseStatus(HttpStatus.CREATED)
    public IncidentHistoryResponse addComment(@PathVariable("id") Long id, @RequestBody AddCommentRequest request) {
        return IncidentHistoryResponse.from(service.addComment(id, request.author(), request.text()));
    }

    /** SCRUM-38 / FR-16 : historique chronologique (plus ancien en premier). 404 si l'incident n'existe pas. */
    @GetMapping("/{id}/history")
    public List<IncidentHistoryResponse> history(@PathVariable("id") Long id) {
        return service.history(id).stream().map(IncidentHistoryResponse::from).toList();
    }
}
