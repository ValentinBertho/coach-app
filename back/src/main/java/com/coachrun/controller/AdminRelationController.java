package com.coachrun.controller;

import com.coachrun.dto.request.AdminEmailRequest;
import com.coachrun.dto.request.AdminNoteRequest;
import com.coachrun.dto.request.AdminReminderRequest;
import com.coachrun.dto.request.FeedbackReplyRequest;
import com.coachrun.dto.response.AdminRelationResponse;
import com.coachrun.entity.enums.CrmTargetType;
import com.coachrun.security.AuthPrincipal;
import com.coachrun.service.AdminRelationService;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Relation client : notes, étiquettes, rappels, e-mails types, fil de vie d'un compte, santé des
 * clubs, réponses aux retours de bêta. Réservé aux administrateurs de la plateforme.
 */
@Tag(name = "Admin — Relation client")
@RestController
@RequestMapping("/admin")
@RequiredArgsConstructor
@PreAuthorize("hasRole('PLATFORM_ADMIN')")
public class AdminRelationController {

    private final AdminRelationService relations;

    /** {@code type} : {@code users} ou {@code clubs}, comme dans les adresses du back-office. */
    @GetMapping("/relations/{type}/{id}")
    public AdminRelationResponse.Panel panel(@PathVariable String type, @PathVariable UUID id) {
        return relations.panel(target(type), id);
    }

    @PostMapping("/relations/{type}/{id}/notes")
    @ResponseStatus(HttpStatus.CREATED)
    public AdminRelationResponse.Note addNote(@PathVariable String type, @PathVariable UUID id,
                                              @Valid @RequestBody AdminNoteRequest request,
                                              @AuthenticationPrincipal AuthPrincipal principal) {
        return relations.addNote(target(type), id, request.body(), principal.userId());
    }

    @DeleteMapping("/relations/notes/{noteId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteNote(@PathVariable UUID noteId) {
        relations.deleteNote(noteId);
    }

    @PutMapping("/relations/{type}/{id}/tags/{tag}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void addTag(@PathVariable String type, @PathVariable UUID id, @PathVariable String tag,
                       @AuthenticationPrincipal AuthPrincipal principal) {
        relations.addTag(target(type), id, tag, principal.userId());
    }

    @DeleteMapping("/relations/{type}/{id}/tags/{tag}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void removeTag(@PathVariable String type, @PathVariable UUID id, @PathVariable String tag) {
        relations.removeTag(target(type), id, tag);
    }

    @PostMapping("/relations/{type}/{id}/reminders")
    @ResponseStatus(HttpStatus.CREATED)
    public AdminRelationResponse.Reminder addReminder(@PathVariable String type, @PathVariable UUID id,
                                                      @Valid @RequestBody AdminReminderRequest request,
                                                      @AuthenticationPrincipal AuthPrincipal principal) {
        return relations.addReminder(target(type), id, request.dueOn(), request.body(), principal.userId());
    }

    @PatchMapping("/relations/reminders/{reminderId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void setReminderDone(@PathVariable UUID reminderId, @RequestParam boolean done) {
        relations.setReminderDone(reminderId, done);
    }

    @DeleteMapping("/relations/reminders/{reminderId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteReminder(@PathVariable UUID reminderId) {
        relations.deleteReminder(reminderId);
    }

    @GetMapping("/relations/reminders")
    public List<AdminRelationResponse.Reminder> openReminders() {
        return relations.openReminders();
    }

    @GetMapping("/relations/tags")
    public List<AdminRelationResponse.TagCount> tags() {
        return relations.tagCounts();
    }

    @GetMapping("/relations/tags/suggested")
    public List<String> suggestedTags() {
        return AdminRelationService.SUGGESTED_TAGS;
    }

    @GetMapping("/relations/tagged")
    public List<AdminRelationResponse.Tagged> tagged(@RequestParam String tag) {
        return relations.tagged(tag);
    }

    @GetMapping("/relations/templates")
    public List<AdminRelationResponse.Template> templates() {
        return relations.templates();
    }

    @PostMapping("/users/{id}/email")
    @ResponseStatus(HttpStatus.CREATED)
    public AdminRelationResponse.Note sendEmail(@PathVariable UUID id, @Valid @RequestBody AdminEmailRequest request,
                                                @AuthenticationPrincipal AuthPrincipal principal) {
        return relations.sendEmail(id, request.subject(), request.body(), principal.userId());
    }

    @GetMapping("/users/{id}/timeline")
    public List<AdminRelationResponse.TimelineItem> timeline(@PathVariable UUID id) {
        return relations.timeline(id);
    }

    @GetMapping("/clubs/health")
    public List<AdminRelationResponse.ClubHealth> clubHealth() {
        return relations.clubHealth();
    }

    @GetMapping("/clubs/{id}/health")
    public AdminRelationResponse.ClubHealth clubHealth(@PathVariable UUID id) {
        return relations.clubHealth(id);
    }

    @PostMapping("/feedback/{id}/reply")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void replyToFeedback(@PathVariable UUID id, @Valid @RequestBody FeedbackReplyRequest request,
                                @AuthenticationPrincipal AuthPrincipal principal) {
        relations.replyToFeedback(id, request.message(), request.status(), principal.userId());
    }

    private static CrmTargetType target(String type) {
        return switch (type.toLowerCase(Locale.ROOT)) {
            case "users", "user" -> CrmTargetType.USER;
            case "clubs", "club" -> CrmTargetType.CLUB;
            default -> throw new com.coachrun.exception.ApiException(HttpStatus.BAD_REQUEST, "Cible inconnue : " + type);
        };
    }
}
