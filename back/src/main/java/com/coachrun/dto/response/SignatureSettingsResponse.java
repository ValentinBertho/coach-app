package com.coachrun.dto.response;

import java.util.List;
import java.util.UUID;

/**
 * Le réglage de la séance signature, vu par le coach : ce que sa page montre, et ce qu'il peut
 * choisir à la place.
 */
public record SignatureSettingsResponse(
        boolean hidden,
        UUID templateId,
        String note,
        /** Ce que la page affiche avec ces réglages ; {@code null} si rien ne s'affiche. */
        SignatureSessionResponse shown,
        List<Choice> choices) {

    public record Choice(UUID id, String name, int useCount, int durationS,
                         List<SignatureSessionResponse.Segment> segments) {
    }
}
