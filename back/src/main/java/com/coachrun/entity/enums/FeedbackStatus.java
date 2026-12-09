package com.coachrun.entity.enums;

/** Avancement du traitement d'un retour de bêta, côté back-office plateforme. */
public enum FeedbackStatus {
    /** Reçu, pas encore lu. C'est la file du matin. */
    NEW,
    /** Retenu : la demande est prévue, pas encore livrée. */
    PLANNED,
    /** Livré : corrigé ou ajouté dans une version. */
    DONE,
    /** Lu et classé sans suite à donner (répondu, doublon, hors sujet). */
    HANDLED
}
