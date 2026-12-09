package com.coachrun.dto.request;

import com.coachrun.entity.enums.ErrorEventStatus;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Changement de statut d'une erreur, avec une note facultative (« corrigé dans #283 »). */
@JsonIgnoreProperties(ignoreUnknown = true)
public record ErrorEventStatusRequest(
        @NotNull ErrorEventStatus status,
        @Size(max = 1000) String note) {
}
