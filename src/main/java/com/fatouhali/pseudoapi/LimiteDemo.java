package com.fatouhali.pseudoapi;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.HandlerInterceptor;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.time.Clock;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Map;

/**
 * Borne ce que la démonstration publique peut coûter : chaque question est
 * facturée par le fournisseur du modèle.
 *
 * <p>Trois compteurs, en mémoire : par visiteur et par heure, par visiteur et
 * par jour, puis pour tout le site et par jour. Le dernier tient même si
 * quelqu'un change d'adresse. {@code 0} éteint une limite. Un redémarrage remet
 * les compteurs à zéro.
 *
 * <p>Ce qu'il reste au visiteur part dans l'en-tête {@link #RESTE} : la page
 * l'affiche, pour que la limite ne soit pas une surprise.
 */
@Component
public class LimiteDemo implements HandlerInterceptor {

    static final String RESTE = "X-Questions-Restantes";

    private static final Logger log = LoggerFactory.getLogger(LimiteDemo.class);

    private static final long HEURE = 3_600_000L;
    private static final long JOUR = 24 * HEURE;
    /** Bien plus que la plus longue question acceptée. */
    private static final long CORPS_MAX = 64 * 1024;

    private final int parHeure;
    private final int parVisiteurEtParJour;
    private final int parJour;
    private final Clock horloge;

    private final Map<String, Integer> deLHeure = new HashMap<>();
    private final Map<String, Integer> duJour = new HashMap<>();
    private boolean adresseInterneSignalee;
    private long heure;
    private long jour;
    private int totalDuJour;

    @Autowired
    public LimiteDemo(@Value("${demo.questions-par-heure-et-par-ip:0}") int parHeure,
                      @Value("${demo.questions-par-jour-et-par-ip:0}") int parVisiteurEtParJour,
                      @Value("${demo.questions-par-jour:0}") int parJour) {
        this(parHeure, parVisiteurEtParJour, parJour, Clock.systemUTC());
    }

    LimiteDemo(int parHeure, int parVisiteurEtParJour, int parJour, Clock horloge) {
        this.parHeure = parHeure;
        this.parVisiteurEtParJour = parVisiteurEtParJour;
        this.parJour = parJour;
        this.horloge = horloge;
    }

    @Override
    public boolean preHandle(HttpServletRequest requete, HttpServletResponse reponse, Object cible) {
        long taille = requete.getContentLengthLong();
        if (taille < 0 || taille > CORPS_MAX) {
            throw new ResponseStatusException(HttpStatus.CONTENT_TOO_LARGE, "Requête trop volumineuse.");
        }
        int reste = compter(requete.getRemoteAddr());
        if (reste != Integer.MAX_VALUE) {
            reponse.setHeader(RESTE, String.valueOf(reste));
        }
        return true;
    }

    /**
     * Qui compte comme un même visiteur. En IPv6, un abonné dispose d'un réseau
     * /64 entier et peut changer d'adresse à volonté : on compte le réseau.
     */
    static String visiteur(String adresse) {
        if (adresse == null || !adresse.contains(":")) {
            return String.valueOf(adresse);
        }
        try {
            byte[] octets = InetAddress.getByName(adresse).getAddress(); // une adresse, pas un nom : aucun appel DNS
            return octets.length == 16 ? HexFormat.of().formatHex(octets, 0, 8) + "/64" : adresse;
        } catch (UnknownHostException e) {
            return adresse;
        }
    }

    /** Compte une question et rend ce qu'il en reste au visiteur, ou refuse (429). */
    synchronized int compter(String adresse) {
        signalerAdresseInterne(adresse);
        String qui = visiteur(adresse);
        long maintenant = horloge.millis();
        if (maintenant / HEURE != heure) {
            heure = maintenant / HEURE;
            deLHeure.clear();
        }
        if (maintenant / JOUR != jour) {
            jour = maintenant / JOUR;
            totalDuJour = 0;
            duJour.clear();
        }
        if (parJour > 0 && totalDuJour >= parJour) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,
                    "La démonstration a atteint sa limite pour aujourd'hui. Revenez demain, ou installez Pseudon chez vous.");
        }
        if (parVisiteurEtParJour > 0 && duJour.getOrDefault(qui, 0) >= parVisiteurEtParJour) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,
                    "Vous avez utilisé vos %d essais du jour. Revenez demain, ou installez Pseudon chez vous."
                            .formatted(parVisiteurEtParJour));
        }
        if (parHeure > 0 && deLHeure.getOrDefault(qui, 0) >= parHeure) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,
                    "Vous avez utilisé vos %d essais de l'heure. Réessayez un peu plus tard, ou installez Pseudon chez vous."
                            .formatted(parHeure));
        }
        // Seules les questions acceptées comptent.
        totalDuJour++;
        int heureFaite = deLHeure.merge(qui, 1, Integer::sum);
        int jourFait = duJour.merge(qui, 1, Integer::sum);
        return Math.min(reste(parHeure, heureFaite),
                Math.min(reste(parVisiteurEtParJour, jourFait), reste(parJour, totalDuJour)));
    }

    private static int reste(int limite, int fait) {
        return limite > 0 ? limite - fait : Integer.MAX_VALUE;
    }

    /**
     * Une adresse interne veut dire que le proxy a caché celle du visiteur :
     * tous ceux qui arrivent ainsi partagent le même compteur. Dit une fois.
     */
    private void signalerAdresseInterne(String adresse) {
        if (adresseInterneSignalee || adresse == null || parHeure == 0) {
            return;
        }
        if (adresse.startsWith("10.") || adresse.startsWith("192.168.") || adresse.matches("172\\.(1[6-9]|2\\d|3[01])\\..*")) {
            adresseInterneSignalee = true;
            log.warn("Adresse de visiteur interne ({}) : ces visiteurs partagent les mêmes limites.", adresse);
        }
    }
}
