package com.fatouhali.pseudoapi;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Sans réseau : une passerelle de poche et un modèle qui répond ce qu'on lui dicte. */
class ChatControllerTest {

    /** Ne connaît que Marie Dupont. PERSON_2 existe dans le coffre, mais n'a pas été envoyé. */
    static class PasserelleDePoche extends Pseudo {
        PasserelleDePoche() {
            super("http://inutile", "", "test", false);
        }

        final List<Terme> termesRecus = new ArrayList<>();
        final List<TypeDonnee> enClairRecus = new ArrayList<>();
        /** Coffre chiffré sous une autre clé : elle masque encore, mais ne restitue plus rien. */
        boolean mauvaiseCle;

        @Override
        public Masque masquer(String texte, List<Terme> termes, List<TypeDonnee> enClair) {
            termesRecus.addAll(termes);
            enClairRecus.addAll(enClair);
            return new Masque(texte.replace("Marie Dupont", "[PERSON_1]"), List.of("PERSON_1"), "espace-1");
        }

        @Override
        public Restitue restituer(String texte, String ou) {
            assertThat(ou).as("même espace qu'au masquage").isEqualTo("espace-1");
            if (mauvaiseCle) {
                return new Restitue(texte, List.of("PERSON_1"));
            }
            // `null` : ce que donne une réponse sans le champ `unresolved`.
            return new Restitue(texte.replace("[PERSON_1]", "Marie Dupont").replace("[PERSON_2]", "Paul Martin"), null);
        }
    }

    private final List<String> vuParLeModele = new ArrayList<>();
    private final PasserelleDePoche passerelle = new PasserelleDePoche();

    private static ChatController.Question question(String message) {
        return new ChatController.Question(message, null);
    }

    private ChatController controleur(String reponseDuModele) {
        ChatModel modele = prompt -> {
            vuParLeModele.add(prompt.getContents());
            return new ChatResponse(List.of(new Generation(new AssistantMessage(reponseDuModele))));
        };
        return new ChatController(passerelle, ChatClient.builder(modele));
    }

    @Test
    void le_modele_ne_voit_que_des_jetons_et_l_appelant_recoit_les_vraies_valeurs() {
        ChatController.Reponse reponse = controleur("Bonjour [PERSON_1], votre dossier est prêt.")
                .chat(question("Écris un mot à Marie Dupont."), false);

        assertThat(vuParLeModele).hasSize(1);
        assertThat(vuParLeModele.get(0)).contains("[PERSON_1]").doesNotContain("Marie Dupont");
        assertThat(reponse.reponse()).isEqualTo("Bonjour Marie Dupont, votre dossier est prêt.");
        assertThat(reponse.nonRestitues()).isEmpty();
    }

    @Test
    void un_jeton_non_restitue_est_signale_meme_sans_details() {
        passerelle.mauvaiseCle = true;
        ChatController.Reponse reponse = controleur("Bonjour [PERSON_1], votre dossier est prêt.")
                .chat(question("Écris un mot à Marie Dupont."), false);

        assertThat(reponse.reponse()).isEqualTo("Bonjour [PERSON_1], votre dossier est prêt.");
        assertThat(reponse.nonRestitues()).containsExactly("PERSON_1");
        assertThat(reponse.envoyeAuModele()).isNull();
    }

    @Test
    void un_jeton_invente_par_le_modele_n_est_pas_restitue() {
        ChatController.Reponse reponse = controleur("[PERSON_1] et [PERSON_2] sont convoqués.")
                .chat(question("Qui est convoqué avec Marie Dupont ?"), false);

        assertThat(reponse.reponse()).isEqualTo("Marie Dupont et [inconnu] sont convoqués.");
    }

    /** La passerelle restitue aussi ces écritures : elles ouvriraient les données d'un autre. */
    @Test
    void un_jeton_etranger_ecrit_autrement_n_est_pas_restitue_non_plus() {
        ChatController.Reponse reponse = controleur(
                "[person_1], [PERSON 1], [PERSON 2], [person_2], \\[PERSON\\_2\\], [PERSON\u00a02]")
                .chat(question("Écris à Marie Dupont."), false);

        assertThat(reponse.reponse())
                .isEqualTo("[person_1], [PERSON 1], [inconnu], [inconnu], [inconnu], [inconnu]");
    }

    @Test
    void un_message_vide_ou_trop_long_est_refuse_avant_tout_appel() {
        for (String message : new String[]{null, "  ", "a".repeat(ChatController.LONGUEUR_MAX + 1)}) {
            assertThatThrownBy(() -> controleur("inutile").chat(question(message), false))
                    .isInstanceOf(ResponseStatusException.class)
                    .hasMessageContaining("400");
        }
        assertThat(vuParLeModele).isEmpty();
    }

    @Test
    void le_formulaire_signale_ses_champs_a_la_passerelle() {
        ChatController.Reponse reponse = controleur("Bonjour [PERSON_1], nous vous proposons vendredi.")
                .formulaire(new ChatController.Formulaire(
                        "Marie Dupont", "marie.dupont@exemple.fr", "06 12 34 56 78",
                        "Je ne pourrai pas venir jeudi.", null), false);

        assertThat(passerelle.termesRecus).containsExactly(
                new Pseudo.Terme("PERSON", "Marie Dupont"),
                new Pseudo.Terme("EMAIL", "marie.dupont@exemple.fr"),
                new Pseudo.Terme("PHONE", "06 12 34 56 78"));
        assertThat(vuParLeModele.get(0)).contains("[PERSON_1]").doesNotContain("Marie Dupont");
        assertThat(reponse.reponse()).isEqualTo("Bonjour Marie Dupont, nous vous proposons vendredi.");
    }

    @Test
    void le_choix_de_l_utilisateur_est_transmis_et_vaut_aussi_pour_les_champs_du_formulaire() {
        controleur("D'accord.").chat(
                new ChatController.Question("Bonjour.", List.of(Pseudo.TypeDonnee.LOC)), false);
        assertThat(passerelle.enClairRecus).containsExactly(Pseudo.TypeDonnee.LOC);

        controleur("D'accord.").formulaire(new ChatController.Formulaire(
                "Marie Dupont", "marie.dupont@exemple.fr", "06 12 34 56 78",
                "Je ne pourrai pas venir jeudi.", List.of(Pseudo.TypeDonnee.PHONE)), false);
        assertThat(passerelle.termesRecus).extracting(Pseudo.Terme::type).containsExactly("PERSON", "EMAIL");
    }

    @Test
    void un_formulaire_incomplet_est_refuse() {
        assertThatThrownBy(() -> controleur("inutile")
                .formulaire(new ChatController.Formulaire("Marie Dupont", null, "06 12 34 56 78", " ", null), false))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("400");
        assertThat(vuParLeModele).isEmpty();
    }

    @Test
    void avec_details_on_voit_les_jetons_sans_aucune_donnee_personnelle() {
        ChatController.Reponse sans = controleur("Bonjour [PERSON_1].")
                .chat(question("Écris à Marie Dupont."), false);
        assertThat(sans.envoyeAuModele()).isNull();
        assertThat(sans.recuDuModele()).isNull();

        ChatController.Reponse avec = controleur("Bonjour [PERSON_1].")
                .chat(question("Écris à Marie Dupont."), true);
        assertThat(avec.reponse()).isEqualTo("Bonjour Marie Dupont.");
        assertThat(avec.envoyeAuModele()).isEqualTo("Écris à [PERSON_1].");
        assertThat(avec.recuDuModele()).isEqualTo("Bonjour [PERSON_1].");
    }

    @Test
    void la_consigne_ne_contient_aucun_jeton_valide() {
        assertThat(ChatController.CONSIGNE).doesNotContainPattern("\\[[A-Z]+_\\d+\\]");
    }
}
