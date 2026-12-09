package com.coachrun.dto.request;

import com.coachrun.entity.enums.ClubOffer;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

/** Offre d'un club, réglée depuis sa fiche dans le back-office. */
public record ClubOfferRequest(
        @NotNull ClubOffer offer,
        /** Fin de l'essai ou du pilote : vide pour une offre sans échéance. */
        LocalDate endsAt,
        @Size(max = 500) String note) {
}
