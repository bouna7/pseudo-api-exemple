package com.fatouhali.pseudoapi;

import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LimiteDemoTest {

    /** Une horloge que le test avance lui-même. */
    static class Horloge extends Clock {
        Instant maintenant = Instant.parse("2026-12-23T10:00:00Z");

        @Override
        public Instant instant() {
            return maintenant;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }
    }

    private final Horloge horloge = new Horloge();

    private static void refusee(LimiteDemo limite, String adresse) {
        assertThatThrownBy(() -> limite.compter(adresse))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("429");
    }

    @Test
    void une_adresse_est_limitee_par_heure_sans_gener_les_autres() {
        LimiteDemo limite = new LimiteDemo(2, 100, horloge);
        limite.compter("1.1.1.1");
        limite.compter("1.1.1.1");
        refusee(limite, "1.1.1.1");
        limite.compter("2.2.2.2");

        horloge.maintenant = horloge.maintenant.plus(Duration.ofHours(1));
        limite.compter("1.1.1.1");
    }

    @Test
    void le_total_du_jour_tient_meme_si_l_adresse_change() {
        LimiteDemo limite = new LimiteDemo(10, 3, horloge);
        for (int i = 0; i < 3; i++) {
            limite.compter("10.0.0." + i);
        }
        refusee(limite, "10.0.0.9");

        horloge.maintenant = horloge.maintenant.plus(Duration.ofDays(1));
        limite.compter("10.0.0.9");
    }

    @Test
    void zero_eteint_les_limites() {
        LimiteDemo limite = new LimiteDemo(0, 0, horloge);
        assertThatCode(() -> {
            for (int i = 0; i < 1000; i++) {
                limite.compter("1.1.1.1");
            }
        }).doesNotThrowAnyException();
    }
}
