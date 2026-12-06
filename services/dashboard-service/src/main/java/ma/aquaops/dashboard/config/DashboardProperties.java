package ma.aquaops.dashboard.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Reglages du Dashboard (application.yml, prefixe « dashboard »). */
@ConfigurationProperties("dashboard")
public record DashboardProperties(
        Services services,
        long silenceSeconds,
        int defaultPeriodHours,
        int maxPeriodDays,
        int connectTimeoutMs,
        int readTimeoutMs) {

    /** Adresse de base de chaque service lu (sans le chemin /api/...). */
    public record Services(String incidentsUrl, String detectionUrl, String telemetryUrl, String assetsUrl) {
    }
}
