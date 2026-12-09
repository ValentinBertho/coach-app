package com.coachrun.controller;

import com.coachrun.dto.response.AdminInsightsResponse;
import com.coachrun.dto.response.AdminTechResponse;
import com.coachrun.security.AuthPrincipal;
import com.coachrun.service.AdminDigestService;
import com.coachrun.service.AdminInsightsService;
import com.coachrun.service.AdminTechService;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Hub de pilotage : indicateurs produit (entonnoir, rétention, adoption, coachs et athlètes à
 * suivre, retours) et santé technique (synchros, temps de réponse).
 */
@Tag(name = "Admin — Indicateurs & santé technique")
@RestController
@RequestMapping("/admin")
@RequiredArgsConstructor
@PreAuthorize("hasRole('PLATFORM_ADMIN')")
public class AdminInsightsController {

    private final AdminInsightsService insights;
    private final AdminTechService tech;
    private final AdminDigestService digest;

    @GetMapping("/insights/funnel")
    public AdminInsightsResponse.Funnel funnel(@RequestParam(defaultValue = "90") int days) {
        return insights.funnel(days);
    }

    /** {@code role} : COACH, ATHLETE ou ALL. */
    @GetMapping("/insights/cohorts")
    public AdminInsightsResponse.Cohorts cohorts(@RequestParam(defaultValue = "ALL") String role,
                                                 @RequestParam(defaultValue = "12") int weeks) {
        return insights.cohorts(role, weeks);
    }

    @GetMapping("/insights/adoption")
    public AdminInsightsResponse.Adoption adoption(@RequestParam(defaultValue = "30") int days) {
        return insights.adoption(days);
    }

    @GetMapping("/insights/at-risk")
    public List<AdminInsightsResponse.CoachAtRisk> coachesAtRisk() {
        return insights.coachesAtRisk();
    }

    @GetMapping("/insights/unplanned")
    public List<AdminInsightsResponse.CoachUnplanned> unplanned() {
        return insights.unplannedAthletes();
    }

    @GetMapping("/insights/feedback")
    public AdminInsightsResponse.FeedbackRate feedback(@RequestParam(defaultValue = "30") int days) {
        return insights.feedbackRate(days);
    }

    @GetMapping("/tech/sync")
    public AdminTechResponse.SyncHealth syncHealth() {
        return tech.syncHealth();
    }

    @GetMapping("/tech/timings")
    public AdminTechResponse.Timings timings(@RequestParam(defaultValue = "7") int days) {
        return tech.timings(days);
    }

    /** Versions du front en circulation et comptes restés sur une ancienne version. */
    @GetMapping("/tech/versions")
    public AdminTechResponse.Versions versions(@RequestParam(defaultValue = "30") int days) {
        return tech.versions(days);
    }

    /** Aperçu du résumé hebdomadaire, tel qu'il partirait lundi. */
    @GetMapping("/digest/preview")
    public AdminDigestService.Digest digestPreview() {
        return digest.build();
    }

    /** Envoie tout de suite le résumé hebdomadaire à l'administrateur connecté. */
    @PostMapping("/digest/send")
    public ResponseEntity<Void> sendDigest(@AuthenticationPrincipal AuthPrincipal principal) {
        digest.sendTo(principal.userId());
        return ResponseEntity.noContent().build();
    }
}
