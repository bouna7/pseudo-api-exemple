package com.fatouhali.pseudoapi;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;

/**
 * Sur le site public, une panne ne dit pas pourquoi : les messages de la
 * passerelle et du modèle contiennent des adresses internes. Le détail va dans
 * le journal ; en local, il reste dans la réponse.
 */
@Profile("site")
@RestControllerAdvice
public class ErreursSobres {

    private static final Logger log = LoggerFactory.getLogger(ErreursSobres.class);

    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<Map<String, String>> repondre(ResponseStatusException e) {
        String message = e.getReason();
        if (e.getStatusCode().is5xxServerError()) {
            log.error("{}", e.getReason());
            message = "La démonstration est momentanément indisponible. Réessayez dans quelques minutes.";
        }
        return ResponseEntity.status(e.getStatusCode()).body(Map.of("message", message == null ? "" : message));
    }
}
