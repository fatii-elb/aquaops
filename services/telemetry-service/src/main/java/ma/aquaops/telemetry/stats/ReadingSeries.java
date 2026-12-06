package ma.aquaops.telemetry.stats;

import java.time.Instant;
import java.util.List;

/**
 * T-10 : serie temporelle agregee par la base. Chaque point couvre [t, t + stepSeconds[ :
 * moyenne, minimum, maximum et nombre de mesures. Au plus « points » points, quel que soit le volume brut.
 */
public record ReadingSeries(String type, Long zoneId, Long sensorId, Instant from, Instant to, long stepSeconds,
                            List<Point> points) {

    public record Point(Instant t, double avg, double min, double max, long count) {
    }
}
