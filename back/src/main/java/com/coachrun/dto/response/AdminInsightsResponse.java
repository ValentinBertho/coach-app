package com.coachrun.dto.response;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Indicateurs de pilotage du back-office : un record par question posée. */
public final class AdminInsightsResponse {

    private AdminInsightsResponse() {
    }

    /** Une personne citée dans un indicateur, avec de quoi ouvrir sa fiche. */
    public record PersonRef(UUID userId, String fullName, String email) {
    }

    // --- 1. Entonnoir d'activation ---------------------------------------------------------

    /**
     * @param count     coachs ayant franchi cette étape et toutes les précédentes
     * @param stuck     coachs arrêtés juste avant cette étape (les vingt plus récents)
     */
    public record FunnelStep(String key, String label, String hint, long count, List<PersonRef> stuck) {
    }

    public record Funnel(int days, long registered, List<FunnelStep> steps) {
    }

    // --- 2. Cohortes de rétention ----------------------------------------------------------

    /**
     * @param retention part des comptes de la cohorte actifs la semaine k après leur inscription
     *                  (k = 1 en tête) ; {@code null} quand cette semaine n'est pas encore passée
     */
    public record Cohort(LocalDate weekStart, long size, List<Double> retention) {
    }

    public record Cohorts(String role, int weeks, List<Cohort> cohorts) {
    }

    // --- 3. Adoption des fonctions ---------------------------------------------------------

    public record Feature(String key, String label, String hint, long clubs, long activeClubs) {
    }

    public record Adoption(int days, long activeClubs, List<Feature> features) {
    }

    // --- 4. Coachs à risque ----------------------------------------------------------------

    /**
     * @param reasons INACTIVE (plus de 14 jours sans visite), NO_PLAN (athlètes actifs, aucune
     *                séance la semaine prochaine), NO_ATHLETE (inscrit depuis 7 jours, aucun athlète)
     */
    public record CoachAtRisk(UUID userId, String fullName, String email, String clubName,
                              Instant lastSeenAt, Instant createdAt, long activeAthletes,
                              long athletesPlannedNextWeek, List<String> reasons) {
    }

    // --- 5. Athlètes sans plan -------------------------------------------------------------

    public record UnplannedAthlete(UUID athleteId, String name, String clubName, LocalDate lastPlannedDate) {
    }

    public record CoachUnplanned(UUID coachId, String coachName, String coachEmail, long activeAthletes,
                                 List<UnplannedAthlete> athletes) {
    }

    // --- 6. Taux de retour -----------------------------------------------------------------

    public record ClubFeedback(UUID clubId, String clubName, long done, long withFeedback) {
    }

    public record FeedbackRate(int days, long done, long withFeedback, List<ClubFeedback> clubs) {
    }
}
