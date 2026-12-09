package com.coachrun.dto.request;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Réponse à un bandeau NPS : une note de 0 à 10 et, si on veut, un mot. */
@JsonIgnoreProperties(ignoreUnknown = true)
public record NpsAnswerRequest(@NotNull @Min(0) @Max(10) Integer score, @Size(max = 2000) String comment) {
}
