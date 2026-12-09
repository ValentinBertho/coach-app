package com.coachrun.controller;

import com.coachrun.dto.request.AnnouncementRequest;
import com.coachrun.dto.response.AdminAnnouncementResponse;
import com.coachrun.dto.response.AdminNpsResponse;
import com.coachrun.security.AuthPrincipal;
import com.coachrun.service.AnnouncementService;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/** Publication des annonces affichées dans l'app, et leur portée. */
@Tag(name = "Admin — Annonces")
@RestController
@RequestMapping("/admin/announcements")
@RequiredArgsConstructor
@PreAuthorize("hasRole('PLATFORM_ADMIN')")
public class AdminAnnouncementController {

    private final AnnouncementService service;

    @GetMapping
    public List<AdminAnnouncementResponse> list() {
        return service.list();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public AdminAnnouncementResponse create(@AuthenticationPrincipal AuthPrincipal principal,
                                            @Valid @RequestBody AnnouncementRequest request) {
        return service.create(request, principal.userId());
    }

    @PutMapping("/{id}")
    public AdminAnnouncementResponse update(@PathVariable UUID id, @Valid @RequestBody AnnouncementRequest request) {
        return service.update(id, request);
    }

    @GetMapping("/{id}/nps")
    public AdminNpsResponse nps(@PathVariable UUID id) {
        return service.nps(id);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID id) {
        service.delete(id);
    }
}
