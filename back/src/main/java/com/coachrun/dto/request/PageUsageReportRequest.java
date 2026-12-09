package com.coachrun.dto.request;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * Lot de temps actif envoyé par le navigateur, environ une fois par minute et à la mise en
 * arrière-plan de l'onglet.
 *
 * <p>La route est le <b>modèle</b> déclaré dans le routeur Angular ({@code /coach/athletes/:id}),
 * jamais l'URL réelle : le motif refuse tout ce qui n'y ressemble pas (pas de point, pas de
 * paramètre de requête, pas d'espace). Les bornes coupent court à un client qui enverrait
 * n'importe quoi : un lot couvre au plus une heure par écran.</p>
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record PageUsageReportRequest(
        @NotNull @Size(max = 40) List<@Valid Entry> entries) {

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Entry(
            @NotBlank @Size(max = 160) @Pattern(regexp = "^/[A-Za-z0-9/:_\\-]*$") String route,
            @Min(0) @Max(3600) long seconds,
            @Min(0) @Max(200) int views) {
    }
}
