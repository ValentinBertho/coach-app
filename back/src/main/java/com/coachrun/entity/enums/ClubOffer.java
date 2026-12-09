package com.coachrun.entity.enums;

/** Offre d'un club côté plateforme, fixée par l'équipe. */
public enum ClubOffer {
    /** Découvre l'application, avec une date de fin. */
    TRIAL,
    /** Club pilote de la bêta : accompagné, retours attendus. */
    PILOT,
    /** Utilise l'application sans payer. */
    FREE,
    /** Client payant. */
    PAID
}
