package com.coachrun.controller;

import com.coachrun.dto.request.ClientErrorRequest;
import com.coachrun.dto.request.PageUsageReportRequest;
import com.coachrun.security.AuthPrincipal;
import com.coachrun.service.ErrorEventService;
import com.coachrun.service.PageUsageService;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Ce que le navigateur remonte pour le pilotage : temps actif par écran et erreurs JavaScript.
 *
 * <p>Ouvert à tout compte connecté, et toujours répondu par 204 : le client n'attend rien, et
 * n'a pas à savoir si sa mesure a été retenue (compte d'administration, session empruntée,
 * plafond d'erreurs atteint).</p>
 */
@Tag(name = "Mesure d'usage")
@RestController
@RequestMapping("/usage")
@RequiredArgsConstructor
public class UsageController {

    private final PageUsageService pageUsageService;
    private final ErrorEventService errorEventService;

    @PostMapping("/pages")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void pages(@AuthenticationPrincipal AuthPrincipal principal,
                      @Valid @RequestBody PageUsageReportRequest request) {
        pageUsageService.record(principal, request);
    }

    @PostMapping("/client-errors")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void clientError(@AuthenticationPrincipal AuthPrincipal principal,
                            @Valid @RequestBody ClientErrorRequest request,
                            HttpServletRequest httpRequest) {
        if (principal == null || principal.impersonated()) {
            // Une session empruntée reproduit un défaut déjà connu : elle ne doit pas le recompter.
            return;
        }
        errorEventService.recordClient(principal.userId(), request, httpRequest.getHeader("User-Agent"));
    }
}
