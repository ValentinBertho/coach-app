package com.coachrun.dto.response;

import java.util.List;
import java.util.UUID;

/**
 * Résultat de la planification d'une séance pour tout un groupe.
 *
 * <p>Les trois compteurs sont ceux de {@link GroupApplyResponse}. S'y ajoute la séance créée chez
 * chacun : sans elle, le calendrier ne pouvait pas annuler le geste — il fallait supprimer la
 * séance athlète par athlète.</p>
 */
public record GroupScheduleResponse(int athletes, int skipped, int created, List<CreatedSession> sessions) {

    public record CreatedSession(UUID athleteId, UUID id) {
    }
}
