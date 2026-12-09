package com.coachrun.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record AdminNoteRequest(@NotBlank @Size(max = 8000) String body) {
}
