package com.coachrun.dto.response;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Le cockpit du back-office : indicateurs clés, santé de l'exploitation, fil du jour. */
public final class AdminCockpitResponse {

    private AdminCockpitResponse() {
    }

    /** Une semaine d'un indicateur ; {@code partial} pour la semaine en cours. */
    public record Point(LocalDate weekStart, Double value, boolean partial) {
    }

    /**
     * @param value    sur les 7 derniers jours glissants (30 pour les inscriptions)
     * @param previous la même fenêtre juste avant, pour l'écart
     * @param unit     {@code count} ou {@code percent} (valeur entre 0 et 1)
     * @param target   cible fixée par l'équipe, {@code null} tant qu'aucune ne l'est
     * @param detail   une précision courte (« dont 3 avec un premier athlète »)
     */
    public record Kpi(String key, String label, String hint, Double value, Double previous, String unit,
                      Double target, List<Point> points, String detail, String link) {
    }

    public record OfferCount(String offer, String label, long clubs) {
    }

    public record Kpis(int weeks, List<Kpi> kpis, List<OfferCount> offers) {
    }

    /**
     * @param lastStatus SUCCESS, ERROR, STARTED ou NONE (pas encore lancée depuis le démarrage)
     * @param schedule   « toutes les 10 min », « chaque jour à 3 h 45 », ou l'expression brute
     */
    public record Task(String key, String schedule, Instant lastRunAt, String lastStatus, Instant nextRunAt,
                       long runs, long failures, Long lastDurationMs, Long maxDurationMs,
                       Instant lastFailureAt, String lastError) {
    }

    /** @param since dernier démarrage du serveur : les compteurs partent de là */
    public record Tasks(Instant since, List<Task> tasks) {
    }

    public record Health(String version, Instant startedAt, long openErrors, long openErrors24h,
                         long syncIssues, long failingTasks, long tasks) {
    }

    /** @param kind SIGNUP_COACH, SIGNUP_ATHLETE, CLUB, ATHLETE, WATCH, FEEDBACK, ERROR */
    public record FeedItem(Instant at, String kind, String title, String detail, String link, UUID refId) {
    }
}
