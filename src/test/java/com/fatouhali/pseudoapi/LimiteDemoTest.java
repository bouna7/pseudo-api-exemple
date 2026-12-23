package com.fatouhali.pseudoapi;

import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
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
        LimiteDemo limite = new LimiteDemo(2, 0, 100, 0, horloge);
        limite.compter("1.1.1.1");
        limite.compter("1.1.1.1");
        refusee(limite, "1.1.1.1");
        limite.compter("2.2.2.2");

        horloge.maintenant = horloge.maintenant.plus(Duration.ofHours(1));
        limite.compter("1.1.1.1");
    }

    @Test
    void le_total_du_jour_tient_meme_si_l_adresse_change() {
        LimiteDemo limite = new LimiteDemo(10, 0, 3, 0, horloge);
        for (int i = 0; i < 3; i++) {
            limite.compter("10.0.0." + i);
        }
        refusee(limite, "10.0.0.9");

        horloge.maintenant = horloge.maintenant.plus(Duration.ofDays(1));
        limite.compter("10.0.0.9");
    }

    @Test
    void un_visiteur_ne_peut_pas_revenir_toute_la_journee() {
        LimiteDemo limite = new LimiteDemo(2, 3, 100, 0, horloge);
        limite.compter("1.1.1.1");
        limite.compter("1.1.1.1");
        horloge.maintenant = horloge.maintenant.plus(Duration.ofHours(1));
        limite.compter("1.1.1.1");
        refusee(limite, "1.1.1.1");
        horloge.maintenant = horloge.maintenant.plus(Duration.ofHours(1));
        refusee(limite, "1.1.1.1");
    }

    @Test
    void le_visiteur_sait_ce_qu_il_lui_reste() {
        LimiteDemo limite = new LimiteDemo(3, 10, 100, 0, horloge);
        assertThat(limite.compter("1.1.1.1")).isEqualTo(2);
        assertThat(limite.compter("1.1.1.1")).isEqualTo(1);
        assertThat(limite.compter("2.2.2.2")).isEqualTo(2);
        assertThat(new LimiteDemo(5, 10, 2, 0, horloge).compter("3.3.3.3")).as("le total du site compte aussi").isEqualTo(1);
    }

    @Test
    void changer_d_adresse_dans_son_reseau_ipv6_ne_remet_pas_a_zero() {
        LimiteDemo limite = new LimiteDemo(1, 0, 100, 0, horloge);
        limite.compter("2001:db8:1:2::1");
        refusee(limite, "2001:db8:1:2:aaaa:bbbb:cccc:dddd");
        limite.compter("2001:db8:1:3::1");
    }

    @Test
    void les_visiteurs_a_l_adresse_cachee_partagent_un_compteur_plus_large() {
        LimiteDemo limite = new LimiteDemo(2, 3, 100, 6, horloge);
        for (int i = 0; i < 6; i++) {
            assertThat(limite.compter("172.19.0.1")).as("rien à annoncer").isEqualTo(Integer.MAX_VALUE);
        }
        refusee(limite, "172.19.0.1");
        assertThat(limite.compter("1.1.1.1")).as("les autres ne sont pas gênés").isEqualTo(1);
        horloge.maintenant = horloge.maintenant.plus(Duration.ofHours(1));
        limite.compter("172.19.0.1");
    }

    @Test
    void les_adresses_cachees_ne_prennent_que_la_moitie_de_la_journee() {
        LimiteDemo limite = new LimiteDemo(5, 5, 4, 50, horloge);
        limite.compter("172.19.0.1");
        limite.compter("172.19.0.1");
        refusee(limite, "172.19.0.1");
        limite.compter("1.1.1.1");
        limite.compter("8.8.8.8");
        refusee(limite, "9.9.9.9");
    }

    @Test
    void zero_eteint_les_limites() {
        LimiteDemo limite = new LimiteDemo(0, 0, 0, 0, horloge);
        assertThatCode(() -> {
            for (int i = 0; i < 1000; i++) {
                limite.compter("1.1.1.1");
            }
        }).doesNotThrowAnyException();
    }
}
