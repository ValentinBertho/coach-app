package com.coachrun.controller;

import com.coachrun.dto.request.NpsAnswerRequest;
import com.coachrun.dto.response.AnnouncementResponse;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.RequestBody;
import com.coachrun.security.AuthPrincipal;
import com.coachrun.service.AnnouncementService;
import com.coachrun.service.AnnouncementService.Interaction;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** Annonce en cours pour le compte connecté, et ce qu'il en fait (vue, clic, fermeture). */
@Tag(name = "Annonces")
@RestController
@RequestMapping("/announcements")
@RequiredArgsConstructor
public class AnnouncementController {

    private final AnnouncementService service;

    /** 204 quand il n'y a rien à montrer. */
    @GetMapping("/current")
    public ResponseEntity<AnnouncementResponse> current(@AuthenticationPrincipal AuthPrincipal principal) {
        return service.current(principal).map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.noContent().build());
    }

    @PostMapping("/{id}/seen")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void seen(@AuthenticationPrincipal AuthPrincipal principal, @PathVariable UUID id) {
        service.mark(principal, id, Interaction.SEEN);
    }

    @PostMapping("/{id}/click")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void click(@AuthenticationPrincipal AuthPrincipal principal, @PathVariable UUID id) {
        service.mark(principal, id, Interaction.CLICKED);
    }

    @PostMapping("/{id}/answer")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void answer(@AuthenticationPrincipal AuthPrincipal principal, @PathVariable UUID id,
                       @Valid @RequestBody NpsAnswerRequest request) {
        service.answer(principal, id, request);
    }

    @PostMapping("/{id}/dismiss")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void dismiss(@AuthenticationPrincipal AuthPrincipal principal, @PathVariable UUID id) {
        service.mark(principal, id, Interaction.DISMISSED);
    }
}
