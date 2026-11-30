package ma.aquaops.detection.ruleadmin;

import java.util.List;
import ma.aquaops.detection.threshold.FieldError;

/** Erreurs metier de l'API des regles, traduites en codes HTTP par RuleAdminExceptionHandler. */
public final class RuleExceptions {

    private RuleExceptions() {
    }

    /** 404 : regle ou version introuvable. */
    public static class NotFound extends RuntimeException {
        public NotFound(String message) {
            super(message);
        }
    }

    /** 400 : valeurs refusees (schema, bornes de surete, coherence), une erreur par champ. */
    public static class Invalid extends RuntimeException {
        private final transient List<FieldError> errors;

        public Invalid(List<FieldError> errors) {
            super("Regle invalide");
            this.errors = errors;
        }

        public List<FieldError> errors() {
            return errors;
        }
    }

    /** 409 : la regle a change depuis la lecture (VERSION_CONFLICT) ou existe deja (ALREADY_EXISTS). */
    public static class Conflict extends RuntimeException {
        private final String code;
        private final Integer currentVersion;

        public Conflict(String code, String message, Integer currentVersion) {
            super(message);
            this.code = code;
            this.currentVersion = currentVersion;
        }

        public String code() {
            return code;
        }

        public Integer currentVersion() {
            return currentVersion;
        }
    }

    /** 403 : l'utilisateur est authentifie mais n'a pas le droit pour cette regle (modele par defaut : administrateur). */
    public static class Forbidden extends RuntimeException {
        public Forbidden(String message) {
            super(message);
        }
    }
}
