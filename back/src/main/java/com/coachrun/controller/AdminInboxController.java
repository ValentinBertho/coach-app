package com.coachrun.controller;

import com.coachrun.dto.request.AdminInboxReplyRequest;
import com.coachrun.dto.request.AdminInboxStartRequest;
import com.coachrun.dto.response.AdminInboxResponse;
import com.coachrun.entity.enums.ConversationStatus;
import com.coachrun.security.AuthPrincipal;
import com.coachrun.service.AdminInboxService;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

/** Messagerie de l'administration : échanger depuis l'adresse Darilab. Réservé aux administrateurs. */
@Tag(name = "Admin — Messagerie")
@RestController
@RequestMapping("/admin/inbox")
@RequiredArgsConstructor
@PreAuthorize("hasRole('PLATFORM_ADMIN')")
public class AdminInboxController {

    private final AdminInboxService inbox;

    @GetMapping("/status")
    public AdminInboxResponse.Status status() {
        return inbox.status();
    }

    @GetMapping("/unread")
    public AdminInboxResponse.Unread unread() {
        return new AdminInboxResponse.Unread(inbox.unread());
    }

    @GetMapping("/conversations")
    public List<AdminInboxResponse.Summary> list(@RequestParam(defaultValue = "inbox") String filter,
                                                 @RequestParam(required = false) String q) {
        return inbox.list(filter, q);
    }

    @GetMapping("/conversations/{id}")
    public AdminInboxResponse.Detail open(@PathVariable UUID id) {
        return inbox.open(id);
    }

    @PostMapping("/conversations")
    @ResponseStatus(HttpStatus.CREATED)
    public AdminInboxResponse.Detail start(@Valid @RequestBody AdminInboxStartRequest r,
                                           @AuthenticationPrincipal AuthPrincipal principal) {
        return inbox.start(r.userId(), r.clubRequestId(), r.email(), r.name(), r.subject(), r.body(), principal.userId());
    }

    @PostMapping("/conversations/{id}/messages")
    public AdminInboxResponse.Detail reply(@PathVariable UUID id, @Valid @RequestBody AdminInboxReplyRequest r,
                                           @AuthenticationPrincipal AuthPrincipal principal) {
        return inbox.reply(id, r.body(), principal.userId());
    }

    @PostMapping("/messages/{id}/retry")
    public AdminInboxResponse.Detail retry(@PathVariable UUID id, @AuthenticationPrincipal AuthPrincipal principal) {
        return inbox.retry(id, principal.userId());
    }

    @PatchMapping("/conversations/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void update(@PathVariable UUID id, @RequestParam(required = false) ConversationStatus status,
                       @RequestParam(required = false) Boolean unread) {
        if (status != null) inbox.setStatus(id, status);
        if (Boolean.TRUE.equals(unread)) inbox.markUnread(id);
    }

    @DeleteMapping("/conversations/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID id) {
        inbox.delete(id);
    }

    @GetMapping("/contacts")
    public List<AdminInboxResponse.ContactOption> contacts(@RequestParam String q) {
        return inbox.contacts(q);
    }

    @GetMapping("/users/{userId}")
    public List<AdminInboxResponse.Summary> forUser(@PathVariable UUID userId) {
        return inbox.forUser(userId);
    }

    @GetMapping("/club-requests/{requestId}")
    public List<AdminInboxResponse.Summary> forClubRequest(@PathVariable UUID requestId) {
        return inbox.forClubRequest(requestId);
    }
}
