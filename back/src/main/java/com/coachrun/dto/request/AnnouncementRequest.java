package com.coachrun.dto.request;

import com.coachrun.entity.enums.AnnouncementAudience;
import com.coachrun.entity.enums.AnnouncementKind;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.Instant;

/**
 * Création ou modification d'une annonce.
 *
 * @param linkUrl  chemin de l'app ({@code /settings}) ou adresse {@code https://} ; rien d'autre,
 *                 pour qu'une annonce ne puisse pas porter un lien {@code javascript:}
 * @param startsAt début d'affichage, maintenant si absent
 * @param endsAt   fin d'affichage, aucune si absent
 * @param kind     INFO (par défaut) ou NPS : le bandeau pose alors la question de 0 à 10
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record AnnouncementRequest(
        @NotBlank @Size(max = 120) String title,
        @Size(max = 1000) String body,
        AnnouncementAudience audience,
        @Size(max = 255) @Pattern(regexp = "^(/(?!/)\\S*|https://\\S+)$",
                message = "Le lien doit être un chemin de l'app (/...) ou une adresse https://") String linkUrl,
        @Size(max = 60) String linkLabel,
        Instant startsAt,
        Instant endsAt,
        Boolean active,
        AnnouncementKind kind) {
}
