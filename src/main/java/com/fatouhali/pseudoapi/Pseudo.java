package com.fatouhali.pseudoapi;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Toute l'intégration de la passerelle : deux appels HTTP.
 *
 * <p>{@code masquer} avant d'envoyer un texte au modèle, {@code restituer}
 * sur sa réponse. Les noms de champs ({@code text}, {@code tenant_id},
 * {@code custom_terms}, {@code tokens}, {@code unresolved}) sont ceux de l'API.
 */
@Component
public class Pseudo {

    /**
     * Le texte masqué, et les jetons qu'il contient — sans crochets : {@code PERSON_3}.
     * {@code espace} est l'espace où ils sont rangés : la restitution doit viser le même.
     */
    public record Masque(String text, List<String> tokens, String espace) {
    }

    private record TexteMasque(String text, List<String> tokens) {
    }

    /**
     * Ce qui peut être laissé en clair : pays, banques, hôpitaux et cliniques. Le
     * reste est toujours masqué. Les noms sont ceux de l'API.
     */
    public enum TypeDonnee {
        COUNTRY, BANK, HOSPITAL
    }

    /**
     * Une valeur que l'appelant sait devoir masquer, et son type : {@code PERSON},
     * {@code EMAIL}, {@code PHONE}… Elle est masquée même si la détection
     * automatique ne l'aurait pas reconnue.
     */
    public record Terme(String type, String value) {
    }

    /**
     * Le texte restitué, et les jetons que la passerelle n'a pas su remplacer —
     * sans crochets. Ils sont restés tels quels dans le texte : sans cette liste,
     * rien ne distingue une restitution complète d'une restitution manquée.
     */
    public record Restitue(String text, List<String> unresolved) {
        public Restitue {
            unresolved = unresolved == null ? List.of() : List.copyOf(unresolved);
        }
    }

    private final RestClient http;
    private final String espace;
    private final boolean espaceParQuestion;

    public Pseudo(@Value("${pseudo.url}") String url,
                  @Value("${pseudo.cle}") String cle,
                  @Value("${pseudo.espace}") String espace,
                  @Value("${pseudo.espace-par-question:false}") boolean espaceParQuestion) {
        this.http = RestClient.builder().baseUrl(url).defaultHeader("X-Api-Key", cle).build();
        this.espace = espace;
        this.espaceParQuestion = espaceParQuestion;
    }

    /**
     * « Marie Dupont » devient « [PERSON_1] ». {@code termes} et {@code enClair}
     * peuvent être vides : tout ce qui est détecté est alors masqué. Ce que
     * {@code enClair} désigne part tel quel au modèle. Il faut une passerelle
     * 0.5.28 ou plus récente : la 0.5.27 refuse ces noms.
     */
    public Masque masquer(String texte, List<Terme> termes, List<TypeDonnee> enClair) {
        // Sur un site public, un espace neuf par question : aucun jeton d'un
        // visiteur n'existe dans l'espace d'un autre.
        String ou = espaceParQuestion ? espace + "-" + UUID.randomUUID() : espace;
        TexteMasque m = appeler("/v1/pseudonymize",
                Map.of("text", texte, "tenant_id", ou, "custom_terms", termes,
                        "unmasked_types", enClair), TexteMasque.class);
        return new Masque(m.text(), m.tokens(), ou);
    }

    /** « [PERSON_1] » redevient « Marie Dupont », dans l'espace où elle a été masquée. */
    public Restitue restituer(String texte, String ou) {
        return appeler("/v1/depseudonymize",
                Map.of("text", texte, "tenant_id", ou), Restitue.class);
    }

    private <T> T appeler(String chemin, Map<String, Object> corps, Class<T> type) {
        try {
            return http.post().uri(chemin).body(corps).retrieve().body(type);
        } catch (RestClientException e) {
            // Passerelle arrêtée, clé refusée, quota atteint : on le dit à l'appelant.
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                    "La passerelle de pseudonymisation n'a pas répondu : " + e.getMessage(), e);
        }
    }
}
