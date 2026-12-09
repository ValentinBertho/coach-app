package com.coachrun.dto.response;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** La page Croissance du back-office : historique, origine des inscriptions, essais, relances. */
public final class AdminGrowthResponse {

    private AdminGrowthResponse() {
    }

    /** @param values une valeur par semaine de {@code History.weeks}, {@code null} sans photo */
    public record MetricHistory(String key, String label, String unit, List<Double> values) {
    }

    /** @param weeks lundis, du plus ancien au plus récent */
    public record History(List<LocalDate> weeks, List<MetricHistory> metrics) {
    }

    public record SourceCount(String source, String label, long coaches, long athletes) {
    }

    /**
     * @param trialsStarted   essais ouverts sur la période (compteur anonyme)
     * @param trialSignups    inscriptions de coachs venus d'un essai sur la période
     * @param countingSince   premier jour compté : avant, les essais n'étaient pas comptés
     */
    public record Sources(int days, long coaches, long athletes, List<SourceCount> sources,
                          long trialsStarted, long trialSignups, Double trialConversion,
                          LocalDate countingSince) {
    }

    public record NudgeSent(UUID userId, String name, String kind, Instant at) {
    }

    /** Un coach qui recevrait une relance au prochain passage, si elles étaient actives. */
    public record NudgePending(UUID userId, String name, String kind, Instant signedUpAt) {
    }

    /** @param enabled réglé dans le back-office ; coupé par défaut */
    public record Nudges(boolean enabled, long sentNoAthlete, long sentNoWorkout, List<NudgeSent> recent,
                         List<NudgePending> pending) {
    }
}
