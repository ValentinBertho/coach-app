package com.coachrun.controller;

import com.coachrun.dto.request.ErrorEventStatusRequest;
import com.coachrun.dto.response.AdminErrorEventResponse;
import com.coachrun.dto.response.AdminPageUsageResponse;
import com.coachrun.dto.response.PageResponse;
import com.coachrun.entity.enums.ErrorEventSource;
import com.coachrun.entity.enums.ErrorEventStatus;
import com.coachrun.service.ErrorEventService;
import com.coachrun.service.PageUsageService;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** Hub de pilotage : usage des écrans et journal d'erreurs à traiter. */
@Tag(name = "Admin — Usage des écrans & erreurs")
@RestController
@RequestMapping("/admin")
@RequiredArgsConstructor
@PreAuthorize("hasRole('PLATFORM_ADMIN')")
public class AdminPilotageController {

    private final PageUsageService pageUsageService;
    private final ErrorEventService errorEventService;

    /** Temps actif par écran et par compte. {@code days} borné entre 1 et 90. */
    @GetMapping("/usage/pages")
    public AdminPageUsageResponse pageUsage(@RequestParam(defaultValue = "30") int days) {
        return pageUsageService.overview(days);
    }

    /** Les écrans d'un compte. */
    @GetMapping("/users/{id}/page-usage")
    public java.util.List<AdminPageUsageResponse.UserPageRow> userPageUsage(
            @PathVariable UUID id, @RequestParam(defaultValue = "30") int days) {
        return pageUsageService.forUser(id, days);
    }

    @GetMapping("/errors")
    public PageResponse<AdminErrorEventResponse> errors(
            @RequestParam(required = false) ErrorEventStatus status,
            @RequestParam(required = false) ErrorEventSource source,
            @PageableDefault(size = 30) Pageable pageable) {
        return errorEventService.list(status, source, pageable);
    }

    @GetMapping("/errors/summary")
    public AdminErrorEventResponse.Summary errorSummary() {
        return errorEventService.summary();
    }

    @PatchMapping("/errors/{id}")
    public AdminErrorEventResponse updateError(@PathVariable UUID id,
                                               @Valid @RequestBody ErrorEventStatusRequest request) {
        return errorEventService.updateStatus(id, request.status(), request.note());
    }
}
