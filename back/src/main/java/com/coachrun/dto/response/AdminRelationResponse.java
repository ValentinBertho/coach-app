package com.coachrun.dto.response;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Relation client du back-office : notes, étiquettes, rappels, fil de vie, santé des clubs. */
public final class AdminRelationResponse {

    private AdminRelationResponse() {
    }

    public record Note(UUID id, String kind, String subject, String body, String authorName, Instant createdAt) {
    }

    public record Reminder(UUID id, String targetType, UUID targetId, String targetLabel, LocalDate dueOn,
                           String body, Instant doneAt, String createdByName, boolean overdue) {
    }

    /** Tout ce que le back-office sait de sa relation avec un compte ou un club. */
    public record Panel(String targetType, UUID targetId, List<String> tags, List<Note> notes,
                        List<Reminder> reminders) {
    }

    public record TagCount(String tag, long count) {
    }

    public record Tagged(String targetType, UUID targetId, String label, String detail, List<String> tags) {
    }

    public record Template(String key, String label, String subject, String body) {
    }

    /** Un événement du fil de vie d'un compte. {@code kind} sert d'icône côté écran. */
    public record TimelineItem(Instant at, String kind, String title, String detail) {
    }

    /** Les quatre composantes du score, chacune sur son barème. */
    public record HealthPart(String key, String label, int points, int max, String detail) {
    }

    public record ClubHealth(UUID clubId, String name, String offer, int score, String level, String levelLabel,
                             long activeAthletes, Instant coachLastSeenAt, List<HealthPart> parts,
                             List<String> tags) {
    }
}
