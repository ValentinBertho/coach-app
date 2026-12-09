package com.coachrun.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** E-mail écrit depuis la fiche d'un compte, après retouche d'un modèle. */
public record AdminEmailRequest(@NotBlank @Size(max = 200) String subject, @NotBlank @Size(max = 8000) String body) {
}
