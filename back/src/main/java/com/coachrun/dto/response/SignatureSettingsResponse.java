package com.coachrun.dto.response;

import java.util.List;
import java.util.UUID;

/**
 * Le réglage de la séance signature, vu par le coach : ce que sa page montre d'elle-même, et ce qu'il
 * peut choisir à la place.
 */
public record SignatureSettingsResponse(
        boolean hidden,
        UUID templateId,
        String note,
        /** La séance montrée quand aucune n'est choisie ; {@code null} si aucune n'a encore été donnée. */
        SignatureSessionResponse automatic,
        List<Choice> choices) {

    public record Choice(UUID id, String name, int useCount, int durationS,
                         List<SignatureSessionResponse.Segment> segments) {
    }
}
