package com.fatouhali.pseudoapi;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.ViewControllerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.io.IOException;

/** Les pages du site, les limites de la démonstration et les en-têtes de sécurité. */
@Configuration
public class SiteConfig implements WebMvcConfigurer {

    private final LimiteDemo limite;

    public SiteConfig(LimiteDemo limite) {
        this.limite = limite;
    }

    @Override
    public void addViewControllers(ViewControllerRegistry pages) {
        for (String page : new String[]{"demo", "documentation", "telechargements", "mentions-legales"}) {
            pages.addViewController("/" + page).setViewName("forward:/" + page + ".html");
        }
    }

    @Override
    public void addInterceptors(InterceptorRegistry intercepteurs) {
        intercepteurs.addInterceptor(limite).addPathPatterns("/api/**");
    }

    /**
     * Les pages ne chargent que leurs propres fichiers : tout le reste est
     * refusé par le navigateur. Swagger UI, qui a ses styles en ligne, n'est pas
     * soumis à cette règle ; il est éteint sur le site public.
     */
    @Bean
    OncePerRequestFilter enTetesDeSecurite() {
        return new OncePerRequestFilter() {
            @Override
            protected void doFilterInternal(HttpServletRequest requete, HttpServletResponse reponse, FilterChain suite)
                    throws ServletException, IOException {
                reponse.setHeader("X-Content-Type-Options", "nosniff");
                reponse.setHeader("X-Frame-Options", "DENY");
                reponse.setHeader("Referrer-Policy", "strict-origin-when-cross-origin");
                if (!requete.getRequestURI().startsWith("/swagger-ui")) {
                    reponse.setHeader("Content-Security-Policy",
                            "default-src 'self'; frame-ancestors 'none'; base-uri 'none'; form-action 'self'");
                }
                suite.doFilter(requete, reponse);
            }
        };
    }
}
