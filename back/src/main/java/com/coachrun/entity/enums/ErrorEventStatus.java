package com.coachrun.entity.enums;

/** Où en est le traitement d'une erreur. */
public enum ErrorEventStatus {
    /** À regarder. Une erreur résolue qui revient repasse ici. */
    OPEN,
    /** Corrigée. Se rouvre si elle se reproduit. */
    RESOLVED,
    /** Bruit connu : on continue de compter, sans la remettre dans la file. */
    IGNORED
}
