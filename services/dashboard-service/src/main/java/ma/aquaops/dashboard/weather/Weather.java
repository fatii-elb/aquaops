package ma.aquaops.dashboard.weather;

import java.time.Instant;

/**
 * Reponse de GET /api/dashboard/weather : conditions actuelles (Open-Meteo).
 *
 * @param observedAt heure de validite de la mesure donnee par Open-Meteo
 * @param fetchedAt  heure a laquelle dashboard-service l'a recue
 * @param stale      vrai si Open-Meteo ne repond plus et que la derniere valeur connue est renvoyee
 */
public record Weather(String location, Double temperatureC, Integer weatherCode, String description, String icon,
                      Double windKmh, Boolean day, Instant observedAt, Instant fetchedAt, boolean stale) {

    /** Libelle francais et icone (Material Symbols) d'un code meteo WMO. */
    static String[] describe(Integer code, Boolean day) {
        boolean night = Boolean.FALSE.equals(day);
        if (code == null) {
            return new String[] {"Inconnu", "help"};
        }
        return switch (code) {
            case 0 -> new String[] {"Ciel dégagé", night ? "clear_night" : "sunny"};
            case 1 -> new String[] {"Plutôt dégagé", night ? "bedtime" : "partly_cloudy_day"};
            case 2 -> new String[] {"Partiellement nuageux", night ? "partly_cloudy_night" : "partly_cloudy_day"};
            case 3 -> new String[] {"Couvert", "cloud"};
            case 45, 48 -> new String[] {"Brouillard", "foggy"};
            case 51, 53, 55, 56, 57 -> new String[] {"Bruine", "rainy_light"};
            case 61, 63, 65, 66, 67 -> new String[] {"Pluie", "rainy"};
            case 71, 73, 75, 77, 85, 86 -> new String[] {"Neige", "weather_snowy"};
            case 80, 81, 82 -> new String[] {"Averses", "rainy_heavy"};
            case 95, 96, 99 -> new String[] {"Orage", "thunderstorm"};
            default -> new String[] {"Inconnu", "help"};
        };
    }
}
