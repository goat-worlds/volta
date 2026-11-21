package ci.volta.backend.security;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;

class LoginThrottleTest {

    private static Clock horloge(AtomicLong ms) {
        return new Clock() {
            @Override public ZoneOffset getZone() { return ZoneOffset.UTC; }
            @Override public Clock withZone(java.time.ZoneId zone) { return this; }
            @Override public Instant instant() { return Instant.ofEpochMilli(ms.get()); }
        };
    }

    @Test
    @DisplayName("Bloque au dixième échec, se libère quand la fenêtre a glissé")
    void fenetreGlissante() {
        AtomicLong now = new AtomicLong(1_000_000);
        LoginThrottle t = new LoginThrottle(horloge(now));
        for (int i = 0; i < LoginThrottle.MAX_ECHECS - 1; i++) {
            t.echec("Jean@Volta.ci");
        }
        assertThat(t.bloque("jean@volta.ci")).isFalse();
        t.echec("jean@volta.ci ");
        assertThat(t.bloque("JEAN@volta.ci")).isTrue();
        assertThat(t.bloque("autre@volta.ci")).isFalse();

        now.addAndGet(LoginThrottle.FENETRE_MS + 1);
        assertThat(t.bloque("jean@volta.ci")).isFalse();
    }

    @Test
    @DisplayName("Un succès efface les échecs")
    void succes() {
        LoginThrottle t = new LoginThrottle();
        for (int i = 0; i < LoginThrottle.MAX_ECHECS; i++) {
            t.echec("x");
        }
        assertThat(t.bloque("x")).isTrue();
        t.succes("x");
        assertThat(t.bloque("x")).isFalse();
    }
}
