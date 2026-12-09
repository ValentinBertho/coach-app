package com.coachrun.dto.response;

import com.coachrun.entity.ErrorEvent;
import com.coachrun.entity.enums.ErrorEventSource;
import com.coachrun.entity.enums.ErrorEventStatus;

import java.time.Instant;
import java.util.UUID;

/** Une erreur regroupée, telle que la file du back-office l'affiche. */
public record AdminErrorEventResponse(
        UUID id,
        ErrorEventSource source,
        ErrorEventStatus status,
        String title,
        String logger,
        String exceptionClass,
        String lastMessage,
        String stackTrace,
        String lastPath,
        String lastMethod,
        String lastCorrelationId,
        String lastAppVersion,
        String lastUserAgent,
        UUID lastUserId,
        long occurrences,
        Instant firstSeenAt,
        Instant lastSeenAt,
        Instant resolvedAt,
        boolean reopened,
        String note) {

    public static AdminErrorEventResponse from(ErrorEvent e) {
        return new AdminErrorEventResponse(e.getId(), e.getSource(), e.getStatus(), e.getTitle(),
                e.getLogger(), e.getExceptionClass(), e.getLastMessage(), e.getStackTrace(),
                e.getLastPath(), e.getLastMethod(), e.getLastCorrelationId(), e.getLastAppVersion(),
                e.getLastUserAgent(), e.getLastUserId(), e.getOccurrences(), e.getFirstSeenAt(),
                e.getLastSeenAt(), e.getResolvedAt(), e.isReopened(), e.getNote());
    }

    /** Compteurs pour l'en-tête de la page et le tableau de bord. */
    public record Summary(long open, long openLast24h, long resolved, long ignored) {
    }
}
