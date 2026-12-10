package com.coachrun.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.UUID;

/**
 * Nouvelle conversation : un compte ({@code userId}), une demande de club ({@code clubRequestId})
 * ou une adresse libre ({@code email}, avec un nom facultatif).
 */
public record AdminInboxStartRequest(
        UUID userId,
        UUID clubRequestId,
        @Size(max = 255) String email,
        @Size(max = 160) String name,
        @NotBlank @Size(max = 200) String subject,
        @NotBlank @Size(max = 20000) String body) {
}
