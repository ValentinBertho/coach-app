package com.coachrun.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record AdminInboxReplyRequest(@NotBlank @Size(max = 20000) String body) {
}
