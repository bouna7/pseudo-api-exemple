package com.fatouhali.pseudoapi;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Deux routes, un seul chemin : masquer, interroger, filtrer, restituer.
 *
 * <p>{@code /api/chat} reçoit un texte libre ; {@code /api/formulaire} reçoit
 * des champs séparés. La seule différence est ce qu'on dit à la passerelle.
 */
@RestController
@Tag(name = "Chat", description = "Interroger le modèle sans lui confier de données personnelles")
public class ChatController {

    /**
     * Les exemples s'écrivent [PERSON_n], jamais [PERSON_1] : un exemple
     * numéroté est un vrai jeton, que le modèle recopierait.
     */
    static final String CONSIGNE = """
            Les éléments entre crochets, de la forme [PERSON_n] ou [EMAIL_n], remplacent \
            des données personnelles. Recopie-les exactement, crochets compris, quand tu \
            en as besoin. N'en invente jamais et ne change jamais leur numéro.
            Les crochets leur sont réservés : n'écris aucun autre texte entre crochets.
            Si une information te manque, ne l'invente pas : dis en toutes lettres \
            qu'elle reste à préciser.""";

    /**
     * Un jeton, y compris recopié de travers : {@code [person_1]}, {@code [PERSON 1]},
     * {@code \\[PERSON\\_1\\]}. La passerelle restitue aussi ces écritures ; un filtre
     * qui ne connaîtrait que la forme exacte les laisserait passer.
     */
    private static final Pattern JETON =
            Pattern.compile("\\\\?\\[([A-Za-z]+)(?:\\\\?_|[ \\u00a0\\u202f])(\\d+)\\\\?\\]");

    /** Au-delà, la question est refusée : chaque caractère se paie auprès du modèle. */
    static final int LONGUEUR_MAX = 4000;

    private static final Logger log = LoggerFactory.getLogger(ChatController.class);

    /** Texte de l'option, commun aux deux formes de demande. */
    private static final String EN_CLAIR = "Facultatif : les types à ne pas masquer, par exemple "
            + "[\"LOC\", \"ORG\"]. Plus on masque, moins le modèle a d'éléments pour analyser les "
            + "données ; mais ces types lui sont envoyés en clair.";

    public record Question(
            @Schema(description = "La question, en clair. Elle peut contenir des données personnelles.",
                    example = "Rédige un court e-mail à Marie Dupont (marie.dupont@exemple.fr) "
                            + "pour lui confirmer son rendez-vous de jeudi à 14 h.")
            String message,
            @Schema(description = EN_CLAIR, example = "[]")
            List<Pseudo.TypeDonnee> enClair) {
    }

    public record Formulaire(
            @Schema(description = "Nom de la personne qui écrit.", example = "Marie Dupont")
            String nom,
            @Schema(description = "Son adresse e-mail.", example = "marie.dupont@exemple.fr")
            String email,
            @Schema(description = "Son numéro de téléphone.", example = "06 12 34 56 78")
            String telephone,
            @Schema(description = "Sa demande, en texte libre.",
                    example = "Je ne pourrai pas venir jeudi à 14 h. Pouvez-vous me proposer un autre "
                            + "créneau avec Maître Hélène Vauclair ?")
            String demande,
            @Schema(description = EN_CLAIR, example = "[]")
            List<Pseudo.TypeDonnee> enClair) {
    }

    /**
     * {@code nonRestitues} n'apparaît que si un jeton est resté dans la réponse :
     * l'appelant doit le savoir, avec ou sans {@code ?details=true}.
     *
     * <p>Les deux derniers champs n'apparaissent qu'avec {@code ?details=true} :
     * ils montrent ce que le modèle a réellement vu : des jetons, et les données
     * que l'utilisateur a choisi de laisser en clair.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Reponse(
            @Schema(description = "La réponse, avec les vraies valeurs restituées.",
                    example = "Bonjour Marie Dupont, nous vous confirmons votre rendez-vous de jeudi à 14 h.")
            String reponse,
            @Schema(description = "Présent seulement si la restitution est incomplète : les jetons que la "
                    + "passerelle n'a pas su remplacer, restés tels quels dans la réponse.",
                    example = "[\"PERSON_1\"]")
            @JsonInclude(JsonInclude.Include.NON_EMPTY)
            List<String> nonRestitues,
            @Schema(description = "Avec details=true : le texte masqué, tel que le modèle l'a reçu.",
                    example = "Rédige un court e-mail à [PERSON_1] ([EMAIL_1]) "
                            + "pour lui confirmer son rendez-vous de jeudi à 14 h.")
            String envoyeAuModele,
            @Schema(description = "Avec details=true : la réponse du modèle, avant restitution.",
                    example = "Bonjour [PERSON_1], nous vous confirmons votre rendez-vous de jeudi à 14 h.")
            String recuDuModele) {
    }

    /** Texte de l'option, commun aux deux routes. */
    private static final String DETAILS = "Ajoute à la réponse le texte masqué envoyé au modèle "
            + "et sa réponse brute, pour voir les jetons. Pour une démonstration ; une vraie "
            + "application ne l'activerait pas.";

    private final Pseudo pseudo;
    private final ChatClient modele;

    public ChatController(Pseudo pseudo, ChatClient.Builder modele) {
        this.pseudo = pseudo;
        this.modele = modele.build();
    }

    @Operation(summary = "Un texte libre",
            description = "La passerelle détecte elle-même les données personnelles du message.")
    @PostMapping(value = "/api/chat", produces = MediaType.APPLICATION_JSON_VALUE)
    public Reponse chat(@RequestBody Question question,
                        @Parameter(description = DETAILS) @RequestParam(defaultValue = "false") boolean details) {
        if (question.message() == null || question.message().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Le message est vide.");
        }
        return repondre(question.message(), List.of(), question.enClair(), details);
    }

    @Operation(summary = "Un formulaire",
            description = "Le modèle rédige la réponse à la demande. Les champs nom, e-mail et téléphone "
                    + "sont signalés à la passerelle : ils sont masqués à coup sûr, partout où ils "
                    + "apparaissent, y compris dans le texte de la demande.")
    @PostMapping(value = "/api/formulaire", produces = MediaType.APPLICATION_JSON_VALUE)
    public Reponse formulaire(@RequestBody Formulaire f,
                              @Parameter(description = DETAILS) @RequestParam(defaultValue = "false") boolean details) {
        if (Stream.of(f.nom(), f.email(), f.telephone(), f.demande()).anyMatch(v -> v == null || v.isBlank())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Les quatre champs sont obligatoires.");
        }
        String texte = "Rédige une réponse courte à cette demande.\n\n%s (%s, %s) écrit :\n%s"
                .formatted(f.nom(), f.email(), f.telephone(), f.demande());

        // Un formulaire sait ce que contient chaque champ : autant le dire à la
        // passerelle plutôt que de compter sur la seule détection automatique.
        // Sauf les champs dont l'utilisateur a choisi de laisser le type en clair :
        // un terme signalé est toujours masqué.
        List<Pseudo.TypeDonnee> enClair = f.enClair() == null ? List.of() : f.enClair();
        List<Pseudo.Terme> champs = Stream.of(
                        new Pseudo.Terme("PERSON", f.nom()),
                        new Pseudo.Terme("EMAIL", f.email()),
                        new Pseudo.Terme("PHONE", f.telephone()))
                .filter(t -> !enClair.contains(Pseudo.TypeDonnee.valueOf(t.type())))
                .toList();
        return repondre(texte, champs, enClair, details);
    }

    private Reponse repondre(String texte, List<Pseudo.Terme> termes, List<Pseudo.TypeDonnee> enClair,
                             boolean details) {
        if (texte.length() > LONGUEUR_MAX) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Le texte est trop long : %d caractères au plus.".formatted(LONGUEUR_MAX));
        }

        // 1. Masquer : les données personnelles deviennent des jetons.
        Pseudo.Masque masque = pseudo.masquer(texte, termes, enClair == null ? List.of() : enClair);

        // 2. Interroger : le modèle ne reçoit que le texte masqué.
        String brut;
        try {
            brut = modele.prompt().system(CONSIGNE).user(masque.text()).call().content();
        } catch (RuntimeException e) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                    "Le modèle n'a pas répondu : " + e.getMessage(), e);
        }

        // Ces deux textes ne contiennent que des jetons : on peut les journaliser.
        // Sauf si l'utilisateur a laissé des données en clair : elles n'ont rien à
        // faire dans un journal.
        if (enClair == null || enClair.isEmpty()) {
            log.info("Envoyé au modèle : {}", masque.text());
            log.info("Reçu du modèle   : {}", brut);
        } else {
            log.info("Types laissés en clair : {} ; textes non journalisés.", enClair);
        }

        // 3. Filtrer : un jeton que le modèle aurait inventé peut exister dans
        //    le coffre et désigner quelqu'un d'autre. On ne restitue que les
        //    jetons qu'on a soi-même envoyés.
        String sur = JETON.matcher(brut).replaceAll(jeton ->
                masque.tokens().contains(jeton.group(1).toUpperCase(Locale.ROOT) + "_" + jeton.group(2))
                        ? Matcher.quoteReplacement(jeton.group())
                        : "[inconnu]");

        // 4. Restituer : les jetons redeviennent les vraies valeurs. Ceux que la
        //    passerelle n'a pas su remplacer sont signalés, jamais passés sous silence.
        Pseudo.Restitue restitue = pseudo.restituer(sur, masque.espace());
        if (!restitue.unresolved().isEmpty()) {
            log.warn("Jetons non restitués : {}", restitue.unresolved());
        }
        return new Reponse(restitue.text(), restitue.unresolved(),
                details ? masque.text() : null, details ? brut : null);
    }
}
