package com.coachrun.dto.request;

import com.coachrun.entity.enums.FeedbackStatus;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Réponse à l'auteur d'un retour, et l'état dans lequel le retour passe ({@code null} : classé). */
public record FeedbackReplyRequest(@NotBlank @Size(max = 4000) String message, FeedbackStatus status) {
}
