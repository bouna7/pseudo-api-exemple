package com.fatouhali.pseudoapi;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.HandlerInterceptor;

import java.time.Clock;
import java.util.HashMap;
import java.util.Map;

/**
 * Borne ce que la démonstration publique peut coûter : chaque question est
 * facturée par le fournisseur du modèle.
 *
 * <p>Deux compteurs, en mémoire : par adresse IP et par heure, puis pour tout
 * le site et par jour. Le second tient même si quelqu'un change d'adresse.
 * {@code 0} éteint une limite. Un redémarrage remet les compteurs à zéro.
 */
@Component
public class LimiteDemo implements HandlerInterceptor {

    private static final long HEURE = 3_600_000L;
    private static final long JOUR = 24 * HEURE;
    /** Bien plus que la plus longue question acceptée. */
    private static final long CORPS_MAX = 64 * 1024;

    private final int parHeure;
    private final int parJour;
    private final Clock horloge;

    private final Map<String, Integer> parAdresse = new HashMap<>();
    private long heure;
    private long jour;
    private int totalDuJour;

    @Autowired
    public LimiteDemo(@Value("${demo.questions-par-heure-et-par-ip:0}") int parHeure,
                      @Value("${demo.questions-par-jour:0}") int parJour) {
        this(parHeure, parJour, Clock.systemUTC());
    }

    LimiteDemo(int parHeure, int parJour, Clock horloge) {
        this.parHeure = parHeure;
        this.parJour = parJour;
        this.horloge = horloge;
    }

    @Override
    public boolean preHandle(HttpServletRequest requete, HttpServletResponse reponse, Object cible) {
        long taille = requete.getContentLengthLong();
        if (taille < 0 || taille > CORPS_MAX) {
            throw new ResponseStatusException(HttpStatus.CONTENT_TOO_LARGE, "Requête trop volumineuse.");
        }
        compter(requete.getRemoteAddr());
        return true;
    }

    synchronized void compter(String adresse) {
        long maintenant = horloge.millis();
        if (maintenant / HEURE != heure) {
            heure = maintenant / HEURE;
            parAdresse.clear();
        }
        if (maintenant / JOUR != jour) {
            jour = maintenant / JOUR;
            totalDuJour = 0;
        }
        if (parJour > 0 && totalDuJour >= parJour) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,
                    "La démonstration a atteint sa limite pour aujourd'hui. Revenez demain, ou installez Pseudon chez vous.");
        }
        if (parHeure > 0 && parAdresse.getOrDefault(adresse, 0) >= parHeure) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,
                    "Vous avez posé beaucoup de questions. Réessayez dans une heure, ou installez Pseudon chez vous.");
        }
        // Seules les questions acceptées comptent.
        totalDuJour++;
        if (parHeure > 0) {
            parAdresse.merge(adresse, 1, Integer::sum);
        }
    }
}
