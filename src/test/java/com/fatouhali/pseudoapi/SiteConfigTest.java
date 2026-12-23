package com.fatouhali.pseudoapi;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.assertj.core.api.Assertions.assertThat;

class SiteConfigTest {

    private static String renvoi(String adresse, String hote, String chemin, String question) {
        MockHttpServletRequest requete = new MockHttpServletRequest("GET", chemin);
        requete.setServerName(hote);
        requete.setQueryString(question);
        return SiteConfig.versAdresseOfficielle(adresse, requete);
    }

    @Test
    void www_renvoie_vers_l_adresse_officielle_a_la_meme_page() {
        assertThat(renvoi("https://pseudon.fr", "www.pseudon.fr", "/demo", null)).isEqualTo("https://pseudon.fr/demo");
        assertThat(renvoi("https://pseudon.fr", "www.pseudon.fr", "/", "a=1")).isEqualTo("https://pseudon.fr/?a=1");
    }

    @Test
    void les_autres_adresses_sont_servies_telles_quelles() {
        assertThat(renvoi("https://pseudon.fr", "pseudon.fr", "/demo", null)).isNull();
        assertThat(renvoi("https://pseudon.fr", "www.autre.fr", "/", null)).isNull();
        assertThat(renvoi("", "www.pseudon.fr", "/", null)).isNull();
    }
}
