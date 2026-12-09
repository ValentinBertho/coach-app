package com.coachrun.dto.response;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Résultat d'un bandeau NPS : le score, sa répartition et les commentaires.
 *
 * <p>NPS = part des notes 9-10 (promoteurs) moins part des notes 0-6 (détracteurs), en points,
 * de -100 à 100. Les 7-8 (passifs) comptent dans le total sans peser d'un côté.</p>
 *
 * @param distribution nombre de réponses pour chaque note, de 0 à 10 (11 cases)
 */
public record AdminNpsResponse(UUID announcementId, String title, long answers, long seen, Integer nps,
                               long promoters, long passives, long detractors, List<Long> distribution,
                               List<RoleScore> byRole, List<Verbatim> verbatims) {

    /** @param role COACH ou ATHLETE */
    public record RoleScore(String role, long answers, Integer nps) {
    }

    public record Verbatim(Instant at, int score, String comment, String role, UUID userId, String name) {
    }

    /** Score NPS arrondi, {@code null} sans réponse. */
    public static Integer score(long promoters, long detractors, long answers) {
        if (answers == 0) {
            return null;
        }
        return (int) Math.round(100.0 * (promoters - detractors) / answers);
    }
}
