package ma.aquaops.notifications.center;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Set;
import org.junit.jupiter.api.Test;

class StreamTicketServiceTest {

    private static final Viewer ALICE = new Viewer("sub-alice", "alice", Set.of("operateur"));

    /** Horloge reglable a la main. */
    static final class MutableClock extends Clock {
        Instant now = Instant.parse("2026-12-05T10:00:00Z");

        @Override
        public ZoneOffset getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }

    @Test
    void ticketAUsageUnique() {
        StreamTicketService service = new StreamTicketService(new MutableClock(), Duration.ofSeconds(30));
        var ticket = service.issue(ALICE);
        assertThat(ticket.value()).hasSizeGreaterThanOrEqualTo(40);
        assertThat(service.redeem(ticket.value())).contains(ALICE);
        assertThat(service.redeem(ticket.value())).isEmpty();
    }

    @Test
    void ticketExpire() {
        MutableClock clock = new MutableClock();
        StreamTicketService service = new StreamTicketService(clock, Duration.ofSeconds(30));
        var ticket = service.issue(ALICE);
        clock.now = clock.now.plusSeconds(30);
        assertThat(service.redeem(ticket.value())).isEmpty();
    }

    @Test
    void ticketInconnuOuVide() {
        StreamTicketService service = new StreamTicketService(new MutableClock(), Duration.ofSeconds(30));
        assertThat(service.redeem(null)).isEmpty();
        assertThat(service.redeem("")).isEmpty();
        assertThat(service.redeem("inconnu")).isEmpty();
    }

    @Test
    void ticketsDifferentsEtPurgeDesExpires() {
        MutableClock clock = new MutableClock();
        StreamTicketService service = new StreamTicketService(clock, Duration.ofSeconds(30));
        var a = service.issue(ALICE);
        var b = service.issue(ALICE);
        assertThat(a.value()).isNotEqualTo(b.value());
        clock.now = clock.now.plusSeconds(60);
        service.issue(ALICE);
        assertThat(service.size()).isEqualTo(1);
    }
}
