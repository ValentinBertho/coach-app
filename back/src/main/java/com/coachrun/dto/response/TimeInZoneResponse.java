package com.coachrun.dto.response;

import java.util.List;
import java.util.UUID;

/**
 * Répartition du temps passé par zone pour une activité réalisée (une barre par métrique : allure,
 * FC…), calculée depuis le flux échantillonné de l'activité et les zones de l'athlète.
 * Cf. PROPOSITION-ZONES-ET-EDITEUR-V2 §3.7 / E7 (V2-7).
 */
public record TimeInZoneResponse(List<Scale> scales) {

    /**
     * Distribution pour une métrique (échelle). {@code bands} donne les bornes de chaque zone de
     * l'athlète (même celles où il n'a passé aucun temps) : c'est ce qui permet au graphique de
     * colorer la courbe d'allure ou de FC selon la zone traversée.
     */
    public record Scale(String metricCode, String metricName, int totalS, List<Bucket> buckets,
                        List<ZoneBand> bands) {
    }

    /** Fourchette d'une zone pour cette métrique (bpm, ou secondes au km pour l'allure). */
    public record ZoneBand(UUID zoneId, String zoneName, String color, double min, double max) {
    }

    /** Temps passé dans une zone donnée. */
    public record Bucket(UUID zoneId, String zoneName, String color, int seconds, double pct) {
    }

    public static TimeInZoneResponse empty() {
        return new TimeInZoneResponse(List.of());
    }
}
