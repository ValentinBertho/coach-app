package com.coachrun.dto.request;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;

/** Cible d'un indicateur du cockpit. Un pourcentage s'écrit entre 0 et 1. */
public record AdminTargetRequest(@NotNull @PositiveOrZero Double value) {
}
