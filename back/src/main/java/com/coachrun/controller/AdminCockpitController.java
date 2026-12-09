package com.coachrun.controller;

import com.coachrun.dto.request.AdminTargetRequest;
import com.coachrun.dto.response.AdminCockpitResponse;
import com.coachrun.security.AuthPrincipal;
import com.coachrun.service.AdminCockpitService;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * Cockpit du tableau de bord admin. Un appel par bloc : si l'un échoue, les autres s'affichent
 * quand même (le tableau de bord d'avant tenait en un seul appel et tombait en entier).
 */
@Tag(name = "Admin — Cockpit")
@RestController
@RequestMapping("/admin/cockpit")
@RequiredArgsConstructor
@PreAuthorize("hasRole('PLATFORM_ADMIN')")
public class AdminCockpitController {

    private final AdminCockpitService cockpit;

    @GetMapping("/kpis")
    public AdminCockpitResponse.Kpis kpis() {
        return cockpit.kpis();
    }

    @PutMapping("/targets/{metric}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void setTarget(@PathVariable String metric, @Valid @RequestBody AdminTargetRequest request,
                          @AuthenticationPrincipal AuthPrincipal principal) {
        cockpit.setTarget(metric, request.value(), principal.userId());
    }

    @DeleteMapping("/targets/{metric}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void clearTarget(@PathVariable String metric, @AuthenticationPrincipal AuthPrincipal principal) {
        cockpit.setTarget(metric, null, principal.userId());
    }

    @GetMapping("/health")
    public AdminCockpitResponse.Health health() {
        return cockpit.health();
    }

    @GetMapping("/tasks")
    public AdminCockpitResponse.Tasks tasks() {
        return cockpit.tasks();
    }

    @GetMapping("/feed")
    public List<AdminCockpitResponse.FeedItem> feed(@RequestParam(defaultValue = "48") int hours) {
        return cockpit.feed(hours);
    }
}
