package com.coachrun.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

public record AdminReminderRequest(@NotNull LocalDate dueOn, @NotBlank @Size(max = 500) String body) {
}
