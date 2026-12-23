package com.coachrun.dto.request;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.Size;

import java.util.UUID;

/** Le choix du coach. {@code templateId} absent : la séance qu'il donne le plus souvent. */
@JsonIgnoreProperties(ignoreUnknown = true)
public record SignatureSettingsRequest(
        UUID templateId,
        @Size(max = 400) String note,
        boolean hidden) {
}
