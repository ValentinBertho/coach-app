package com.coachrun.entity.enums;

/** D'où vient une erreur du journal de pilotage. */
public enum ErrorEventSource {
    /** Journal ERROR du serveur : requête en 500, tâche planifiée, intégration. */
    SERVER,
    /** Erreur JavaScript non rattrapée dans le navigateur d'un utilisateur connecté. */
    CLIENT
}
