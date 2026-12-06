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
        int readTimeoutMs,
        WaterQuality waterQuality,
        Weather weather) {

    public DashboardProperties {
        waterQuality = waterQuality != null ? waterQuality : new WaterQuality(6.5, 8.5, 0.5, 0.2, 1.0);
        weather = weather != null ? weather : new Weather(false, null, "Rabat", 34.0209, -6.8416, 600, 2000, 3000);
    }

    /**
     * Bornes de conformite de la qualite de l'eau. Memes valeurs (et memes variables d'environnement) que la regle
     * WATER_QUALITY de detection-service.
     */
    public record WaterQuality(double phMin, double phMax, double turbidityMax, double chlorineMin,
                               double chlorineMax) {
    }

    /** Meteo (Open-Meteo, sans cle). cacheSeconds : duree pendant laquelle une reponse est reutilisee. */
    public record Weather(boolean enabled, String url, String location, double latitude, double longitude,
                          long cacheSeconds, int connectTimeoutMs, int readTimeoutMs) {
    }

    /** Adresse de base de chaque service lu (sans le chemin /api/...). */
    public record Services(String incidentsUrl, String detectionUrl, String telemetryUrl, String assetsUrl) {
    }
}
