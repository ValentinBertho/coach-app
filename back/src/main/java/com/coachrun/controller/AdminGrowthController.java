package com.coachrun.controller;

import com.coachrun.dto.response.AdminGrowthResponse;
import com.coachrun.security.AuthPrincipal;
import com.coachrun.service.AdminGrowthService;
import com.coachrun.service.AutoNudgeService;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** Croissance : historique hebdomadaire, origine des inscriptions, essais, relances automatiques. */
@Tag(name = "Admin — Croissance")
@RestController
@RequestMapping("/admin/growth")
@RequiredArgsConstructor
@PreAuthorize("hasRole('PLATFORM_ADMIN')")
public class AdminGrowthController {

    private final AdminGrowthService growth;
    private final AutoNudgeService nudges;

    @GetMapping("/history")
    public AdminGrowthResponse.History history(@RequestParam(defaultValue = "26") int weeks) {
        return growth.history(weeks);
    }

    /** Prend la photo tout de suite (sans attendre lundi) ; ne réécrit pas une semaine déjà prise. */
    @PostMapping("/history/snapshot")
    public AdminGrowthResponse.History snapshot() {
        growth.snapshot();
        return growth.history(26);
    }

    @GetMapping("/sources")
    public AdminGrowthResponse.Sources sources(@RequestParam(defaultValue = "90") int days) {
        return growth.sources(days);
    }

    @GetMapping("/nudges")
    public AdminGrowthResponse.Nudges nudges() {
        return nudges.overview();
    }

    /** {@code {"enabled": true}} active les relances automatiques, {@code false} les coupe. */
    @PutMapping("/nudges")
    public AdminGrowthResponse.Nudges setNudges(@AuthenticationPrincipal AuthPrincipal principal,
                                                @RequestBody Map<String, Boolean> body) {
        nudges.setEnabled(Boolean.TRUE.equals(body.get("enabled")), principal.userId());
        return nudges.overview();
    }
}
