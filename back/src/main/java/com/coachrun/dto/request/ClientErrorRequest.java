package com.coachrun.dto.request;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.Size;

/**
 * Erreur JavaScript non rattrapée, signalée par le navigateur d'un utilisateur connecté.
 *
 * @param route modèle de la route Angular active ({@code /coach/athletes/:id}), pas l'URL réelle
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record ClientErrorRequest(
        @Size(max = 120) String name,
        @Size(max = 1000) String message,
        @Size(max = 8000) String stack,
        @Size(max = 160) String route,
        @Size(max = 32) String appVersion) {
}
