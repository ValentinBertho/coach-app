package com.coachrun.dto.request;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.Pattern;

/**
 * Couleur d'une séance au calendrier (« #RRGGBB »), ou {@code null} pour revenir à la couleur
 * de son type. Le motif borne la valeur à ce que la colonne {@code workouts.color} accepte.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record WorkoutColorRequest(@Pattern(regexp = "^#[0-9a-fA-F]{6}$") String color) {
}
