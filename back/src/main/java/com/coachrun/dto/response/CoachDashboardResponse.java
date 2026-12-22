package com.coachrun.dto.response;

import java.util.List;

/** Indicateurs du tableau de bord coach. */
public record CoachDashboardResponse(
        long activeAthletes,
        long pendingInvitations,
        long sessionsToReview,
        long completedThisWeek,
        List<RaceObjectiveResponse> upcomingRaces,
        /** Étapes de démarrage, ou {@code null} une fois qu'une séance porte une allure. */
        GettingStarted gettingStarted) {

    /**
     * @param athleteId      l'athlète à compléter, ou {@code null} s'il n'y en a pas encore
     * @param athleteName    son prénom, pour le nommer dans l'étape
     * @param reference      un chrono, une VMA ou un seuil est connu
     * @param sessionPlanned une séance lui est déjà planifiée
     */
    public record GettingStarted(java.util.UUID athleteId, String athleteName,
                                 boolean reference, boolean sessionPlanned) {
    }

}
