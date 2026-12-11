package ma.aquaops.detection.ruleadmin;

import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

/** Traduit les erreurs de l'API des regles en reponses JSON : 400 {errors}, 403, 404, 409 {code, currentVersion}. */
@RestControllerAdvice(assignableTypes = {RuleAdminController.class, ma.aquaops.detection.threshold.ThresholdController.class})
public class RuleAdminExceptionHandler {

    private final ApplicationEventPublisher events;
    private final Clock clock;

    public RuleAdminExceptionHandler(ApplicationEventPublisher events, Clock clock) {
        this.events = events;
        this.clock = clock;
    }

    @ExceptionHandler(RuleExceptions.Invalid.class)
    ResponseEntity<Map<String, Object>> invalid(RuleExceptions.Invalid e) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(Map.of("errors", e.errors()));
    }

    @ExceptionHandler(RuleExceptions.NotFound.class)
    ResponseEntity<Map<String, Object>> notFound(RuleExceptions.NotFound e) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("message", e.getMessage()));
    }

    @ExceptionHandler(RuleExceptions.Conflict.class)
    ResponseEntity<Map<String, Object>> conflict(RuleExceptions.Conflict e) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("code", e.code());
        body.put("message", e.getMessage());
        if (e.currentVersion() != null) {
            body.put("currentVersion", e.currentVersion());
        }
        return ResponseEntity.status(HttpStatus.CONFLICT).body(body);
    }

    /** Deux ecritures simultanees : la seconde est refusee sans ecraser la premiere. */
    @ExceptionHandler(ObjectOptimisticLockingFailureException.class)
    ResponseEntity<Map<String, Object>> lock(ObjectOptimisticLockingFailureException e) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("code", "VERSION_CONFLICT",
                "message", "La regle a ete modifiee entre-temps. Rechargez-la avant de reessayer."));
    }

    /** Creation simultanee de la meme surcharge : la contrainte d'unicite a joue. */
    @ExceptionHandler(DataIntegrityViolationException.class)
    ResponseEntity<Map<String, Object>> integrity(DataIntegrityViolationException e) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("code", "ALREADY_EXISTS",
                "message", "Cette regle existe deja pour cette zone."));
    }

    /** 403 metier (modele par defaut) : trace dans le journal d'audit comme tout refus d'acces. */
    @ExceptionHandler(RuleExceptions.Forbidden.class)
    ResponseEntity<Map<String, Object>> forbidden(RuleExceptions.Forbidden e, Authentication auth) {
        String actor = auth == null ? "anonyme" : RuleAdminController.username(auth);
        events.publishEvent(new RuleAuditEvent(RuleAuditEvent.VERSION, "RULE_ACCESS_DENIED", null, null, null, null,
                actor, RuleAdminController.actor(auth).role(), null, List.of(), e.getMessage(), clock.instant()));
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("message", e.getMessage()));
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class})
    ResponseEntity<Map<String, Object>> unreadable(Exception e) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(Map.of("errors",
                List.of(new ma.aquaops.detection.threshold.FieldError("body", "Requete illisible ou valeur inconnue."))));
    }
}
