package ma.aquaops.notifications.center;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Map;
import java.util.Optional;
import tools.jackson.databind.JsonNode;

/**
 * Transforme un evenement Kafka (incident-events v1, anomaly-detected v1) en notification.
 * Classe pure, sans Spring : testee seule. Renvoie vide pour un evenement d'une autre version ou incomplet.
 */
public final class NotificationFactory {

    public static final String SOURCE_INCIDENTS = "incident-events";
    public static final String SOURCE_ANOMALIES = "anomaly-detected";
    public static final String TYPE_ANOMALY = "ANOMALY_DETECTED";

    private static final Map<String, String> SEVERITY_LABELS = Map.of(
        "LOW", "faible", "MEDIUM", "moyenne", "HIGH", "haute", "CRITICAL", "critique");

    private static final Map<String, String> STATUS_LABELS = Map.of(
        "OPEN", "Ouvert", "CONFIRMED", "Confirmé", "ASSIGNED", "Affecté",
        "IN_PROGRESS", "En cours", "RESOLVED", "Résolu", "CLOSED", "Clos");

    private static final Map<String, String> ANOMALY_LABELS = Map.of(
        "LEAK_SUSPECTED", "fuite probable",
        "SENSOR_SILENT", "capteur silencieux",
        "PUMP_FAULT", "pompe en défaut",
        "LOW_LEVEL", "niveau de réservoir bas",
        "WATER_QUALITY", "qualité de l'eau hors seuils");

    private NotificationFactory() {
    }

    public static int severityRank(String severity) {
        if (severity == null) {
            return 0;
        }
        return switch (severity) {
            case "LOW" -> 1;
            case "MEDIUM" -> 2;
            case "HIGH" -> 3;
            case "CRITICAL" -> 4;
            default -> 0;
        };
    }

    /** Evenement du topic incident-events (contrat v1). */
    public static Optional<NotificationEntity> fromIncidentEvent(JsonNode node, String rawJson, Instant now) {
        if (!"1".equals(text(node, "eventVersion"))) {
            return Optional.empty();
        }
        String eventType = text(node, "eventType");
        Integer incidentId = integer(node, "incidentId");
        if (eventType == null || incidentId == null) {
            return Optional.empty();
        }
        Integer zoneId = integer(node, "zoneId");
        String status = text(node, "status");
        // Le contrat parle de « priority » ; « severity » est accepte pour les anciens producteurs.
        String severity = knownSeverity(Optional.ofNullable(text(node, "priority")).orElse(text(node, "severity")));
        String assignedTo = text(node, "assignedTo");
        String actor = text(node, "actor");
        Instant occurredAt = instant(node, "occurredAt", now);

        String ref = "Incident #" + incidentId;
        String zone = zoneId != null ? " dans la zone " + zoneId : "";
        String by = actor != null ? " par " + actor : "";
        String title;
        String message;
        switch (eventType) {
            case "INCIDENT_CREATED" -> {
                title = "Nouvel incident #" + incidentId;
                message = ref + " ouvert" + zone
                    + (severity != null ? " (priorité " + SEVERITY_LABELS.get(severity) + ")" : "") + ".";
            }
            case "INCIDENT_CONFIRMED" -> {
                title = ref + " confirmé";
                message = ref + zone + " a été confirmé" + by + ".";
            }
            case "INCIDENT_ASSIGNED" -> {
                title = ref + " affecté";
                message = ref + zone + " a été affecté" + (assignedTo != null ? " à " + assignedTo : "") + by + ".";
            }
            case "INCIDENT_STATUS_CHANGED" -> {
                title = ref + " : changement d'état";
                message = ref + zone + " est maintenant « " + STATUS_LABELS.getOrDefault(status, String.valueOf(status)) + " »" + by + ".";
            }
            case "INCIDENT_RESOLVED" -> {
                title = ref + " résolu";
                message = ref + zone + " a été résolu" + by + ".";
            }
            case "INCIDENT_CLOSED" -> {
                title = ref + " clos";
                message = ref + zone + " a été clos" + by + ".";
            }
            default -> {
                title = ref + " : mise à jour";
                message = "Événement " + eventType + " sur l'" + ref.toLowerCase() + zone + ".";
            }
        }

        NotificationEntity n = base(eventType, "INCIDENT", severity, title, message, SOURCE_INCIDENTS, rawJson, now);
        n.zoneId = zoneId;
        n.incidentId = incidentId;
        n.anomalyId = text(node, "anomalyId");
        n.incidentStatus = status;
        n.assignedTo = assignedTo;
        n.actor = actor;
        n.occurredAt = occurredAt;
        // Un meme evenement relu (rejeu Kafka) a la meme cle : il n'est enregistre qu'une fois.
        n.dedupKey = "incident:" + incidentId + ":" + eventType + ":" + status + ":" + occurredAt;
        return Optional.of(n);
    }

    /** Mission enregistrée dans Assets, émise par son outbox après commit. */
    public static Optional<NotificationEntity> fromMissionEvent(JsonNode node, String rawJson, Instant now) {
        if (!"1".equals(text(node,"eventVersion")) || !"INTERVENTION_ASSIGNED".equals(text(node,"eventType"))) return Optional.empty();
        Integer incidentId=integer(node,"incidentId"), interventionId=integer(node,"interventionId");
        String eventId=text(node,"eventId"), technician=text(node,"assignedTo");
        if (incidentId==null || incidentId<=0 || interventionId==null || interventionId<=0 || technician==null || technician.length()>100
                || eventId==null || !eventId.matches("[0-9a-fA-F-]{36}")) return Optional.empty();
        NotificationEntity n=base("INTERVENTION_ASSIGNED","INCIDENT","MEDIUM",
                "Nouvelle mission INT-"+interventionId,
                "L'intervention INT-"+interventionId+" (incident #"+incidentId+") est affectée à "+technician+".","intervention-events",rawJson,now);
        String recipientId=text(node,"recipientId");
        if (recipientId!=null && recipientId.length()>128) return Optional.empty();
        n.recipientId=recipientId;
        n.incidentId=incidentId;n.assignedTo=technician;n.actor=truncate(java.util.Objects.toString(text(node,"actor"),"system"),100);
        n.occurredAt=instant(node,"occurredAt",now);n.dedupKey="mission:"+eventId;
        return Optional.of(n);
    }

    /** Evenement du topic anomaly-detected (contrat v1). */
    public static Optional<NotificationEntity> fromAnomalyEvent(JsonNode node, String rawJson, Instant now) {
        if (!"1".equals(text(node, "eventVersion"))) {
            return Optional.empty();
        }
        String anomalyId = text(node, "anomalyId");
        String type = text(node, "type");
        Integer zoneId = integer(node, "zoneId");
        if (anomalyId == null || type == null) {
            return Optional.empty();
        }
        Integer sensorId = integer(node, "sensorId");
        String severity = knownSeverity(text(node, "severity"));
        String label = ANOMALY_LABELS.getOrDefault(type, type.toLowerCase());
        String title = "Anomalie : " + label;
        String message = capitalize(label) + " détectée"
            + (zoneId != null ? " dans la zone " + zoneId : "")
            + (sensorId != null ? " (capteur " + sensorId + ")" : "") + ".";

        NotificationEntity n = base(TYPE_ANOMALY, "ANOMALY", severity, title, message, SOURCE_ANOMALIES, rawJson, now);
        n.zoneId = zoneId;
        n.sensorId = sensorId;
        n.anomalyId = anomalyId;
        n.occurredAt = instant(node, "detectedAt", now);
        n.dedupKey = "anomaly:" + anomalyId;
        // Une anomalie persistante republiee avec un nouvel identifiant reste dans le meme groupe (fenetre).
        String dedupKey = text(node, "dedupKey");
        n.dedupGroup = "anomaly:" + (dedupKey != null ? dedupKey : type + ":" + zoneId + ":" + sensorId);
        return Optional.of(n);
    }

    private static NotificationEntity base(String type, String category, String severity, String title, String message,
            String source, String rawJson, Instant now) {
        NotificationEntity n = new NotificationEntity();
        n.type = type;
        n.category = category;
        n.severity = severity;
        n.severityRank = severityRank(severity);
        n.title = truncate(title, 200);
        n.message = truncate(message, 1000);
        n.source = source;
        n.payload = rawJson;
        n.createdAt = now;
        return n;
    }

    private static String knownSeverity(String value) {
        return value != null && SEVERITY_LABELS.containsKey(value) ? value : null;
    }

    private static String text(JsonNode node, String field) {
        JsonNode v = node.get(field);
        if (v == null || v.isNull()) {
            return null;
        }
        String s = v.asString("").trim();
        return s.isEmpty() ? null : s;
    }

    private static Integer integer(JsonNode node, String field) {
        JsonNode v = node.get(field);
        if (v == null || v.isNull()) {
            return null;
        }
        if (v.isIntegralNumber()) {
            return v.asInt();
        }
        try {
            return Integer.valueOf(v.asString("").trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static Instant instant(JsonNode node, String field, Instant fallback) {
        String s = text(node, field);
        if (s == null) {
            return fallback;
        }
        try {
            return Instant.parse(s);
        } catch (DateTimeParseException e) {
            return fallback;
        }
    }

    private static String capitalize(String s) {
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    private static String truncate(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max - 1) + "…";
    }
}
