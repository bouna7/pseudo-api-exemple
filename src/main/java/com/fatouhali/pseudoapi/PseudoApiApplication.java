package com.fatouhali.pseudoapi;

import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.info.Info;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
@OpenAPIDefinition(info = @Info(
        title = "pseudo-api-exemple",
        version = "0.0.1",
        description = "Une API où le modèle de langage ne reçoit que des jetons : les données "
                + "personnelles sont masquées avant l'appel et restituées dans la réponse."))
public class PseudoApiApplication {

    public static void main(String[] args) {
        SpringApplication.run(PseudoApiApplication.class, args);
    }
}
