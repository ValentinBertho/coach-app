package com.coachrun.service;

import com.coachrun.dto.request.ClientErrorRequest;
import com.coachrun.dto.response.AdminErrorEventResponse;
import com.coachrun.dto.response.PageResponse;
import com.coachrun.entity.ErrorEvent;
import com.coachrun.entity.enums.ErrorEventSource;
import com.coachrun.entity.enums.ErrorEventStatus;
import com.coachrun.exception.NotFoundException;
import com.coachrun.repository.ErrorEventRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * Journal des erreurs du hub de pilotage : enregistrement regroupé, file de traitement.
 *
 * <p>Deux entrées : le journal ERROR du serveur (capté par {@code ErrorEventCapture}, qui
 * couvre les 500 <i>et</i> les tâches planifiées — une synchro Strava qui échoue la nuit ne passe
 * par aucune requête) et les erreurs JavaScript non rattrapées que les navigateurs signalent.</p>
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ErrorEventService {

    /** Ce qu'il faut savoir d'une occurrence, quelle que soit sa source. */
    public record Occurrence(
            ErrorEventSource source,
            String title,
            String logger,
            String exceptionClass,
            String message,
            String stackTrace,
            String groupingKey,
            String path,
            String method,
            String correlationId,
            String appVersion,
            String userAgent,
            UUID userId,
            Instant at) {
    }

    private static final Pattern UUID_LIKE =
            Pattern.compile("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");
    private static final Pattern NUMBERS = Pattern.compile("\\d+");
    private static final int STACK_MAX = 8000;

    /** Plafond d'erreurs navigateur par compte et par heure : un écran en boucle ne noie pas la file. */
    private static final int CLIENT_LIMIT_PER_HOUR = 30;
    private final Map<UUID, long[]> clientBudget = new ConcurrentHashMap<>();

    private final ErrorEventRepository repository;
    private final ClockService clock;

    /** Enregistre une occurrence (nouvelle ligne ou cumul). Appelé hors requête, en transaction. */
    @Transactional
    public void record(Occurrence o, long count) {
        String fingerprint = fingerprint(o.source().name() + "|" + o.groupingKey());
        ErrorEvent e = repository.findByFingerprint(fingerprint).orElseGet(() -> {
            ErrorEvent created = new ErrorEvent();
            created.setFingerprint(fingerprint);
            created.setSource(o.source());
            created.setFirstSeenAt(o.at());
            return created;
        });
        e.setTitle(cut(o.title(), 300));
        e.setLogger(cut(o.logger(), 255));
        e.setExceptionClass(cut(o.exceptionClass(), 255));
        e.setLastMessage(cut(o.message(), 1000));
        if (o.stackTrace() != null) {
            e.setStackTrace(cut(o.stackTrace(), STACK_MAX));
        }
        e.setLastPath(cut(normalizePath(o.path()), 255));
        e.setLastMethod(cut(o.method(), 8));
        e.setLastCorrelationId(cut(o.correlationId(), 64));
        if (o.appVersion() != null) e.setLastAppVersion(cut(o.appVersion(), 32));
        if (o.userAgent() != null) e.setLastUserAgent(cut(o.userAgent(), 255));
        if (o.userId() != null) e.setLastUserId(o.userId());
        e.setOccurrences(e.getOccurrences() + Math.max(1, count));
        e.setLastSeenAt(o.at());
        // Une erreur déclarée corrigée qui revient est une régression : elle repasse en tête de
        // file. Une erreur ignorée continue d'être comptée sans revenir.
        if (e.getStatus() == ErrorEventStatus.RESOLVED) {
            e.setStatus(ErrorEventStatus.OPEN);
            e.setReopened(true);
            e.setResolvedAt(null);
        }
        repository.save(e);
    }

    /**
     * Erreur signalée par un navigateur. Bornée par compte : un écran qui lève en boucle ne doit
     * ni remplir la table ni charger la base.
     */
    @Transactional
    public void recordClient(UUID userId, ClientErrorRequest request, String userAgent) {
        if (!takeClientBudget(userId)) {
            return;
        }
        String name = blankTo(request.name(), "Error");
        String message = blankTo(request.message(), "(sans message)");
        String route = request.route();
        String key = name + "|" + normalizeMessage(message) + "|" + (route == null ? "" : route);
        record(new Occurrence(ErrorEventSource.CLIENT,
                name + " : " + message,
                null,
                name,
                message,
                request.stack(),
                key,
                route,
                null,
                null,
                request.appVersion(),
                userAgent,
                userId,
                clock.instant()), 1);
    }

    public PageResponse<AdminErrorEventResponse> list(ErrorEventStatus status, ErrorEventSource source,
                                                      Pageable pageable) {
        return PageResponse.from(repository.search(status, source, pageable), AdminErrorEventResponse::from);
    }

    public AdminErrorEventResponse.Summary summary() {
        Instant dayAgo = clock.instant().minus(Duration.ofHours(24));
        return new AdminErrorEventResponse.Summary(
                repository.countByStatus(ErrorEventStatus.OPEN),
                repository.countByStatusAndLastSeenAtAfter(ErrorEventStatus.OPEN, dayAgo),
                repository.countByStatus(ErrorEventStatus.RESOLVED),
                repository.countByStatus(ErrorEventStatus.IGNORED));
    }

    @Transactional
    public AdminErrorEventResponse updateStatus(UUID id, ErrorEventStatus status, String note) {
        ErrorEvent e = repository.findById(id)
                .orElseThrow(() -> new NotFoundException("Erreur introuvable."));
        e.setStatus(status);
        e.setResolvedAt(status == ErrorEventStatus.RESOLVED ? clock.instant() : null);
        if (status != ErrorEventStatus.OPEN) {
            e.setReopened(false);
        }
        if (note != null) {
            e.setNote(cut(note.isBlank() ? null : note.trim(), 1000));
        }
        return AdminErrorEventResponse.from(repository.save(e));
    }

    private boolean takeClientBudget(UUID userId) {
        long hour = clock.instant().getEpochSecond() / 3600;
        if (clientBudget.size() > 10_000) {
            clientBudget.clear();
        }
        long[] slot = clientBudget.compute(userId, (k, v) ->
                v == null || v[0] != hour ? new long[]{hour, 1} : new long[]{hour, v[1] + 1});
        return slot[1] <= CLIENT_LIMIT_PER_HOUR;
    }

    /** {@code /clubs/3f2…/athletes/9a1…} → {@code /clubs/{id}/athletes/{id}}. */
    public static String normalizePath(String path) {
        if (path == null) {
            return null;
        }
        String p = UUID_LIKE.matcher(path).replaceAll("{id}");
        return p.replaceAll("/\\d+(?=/|$)", "/{n}");
    }

    /** Les nombres varient d'une occurrence à l'autre (identifiants, durées) : on les gomme. */
    static String normalizeMessage(String message) {
        String m = UUID_LIKE.matcher(message).replaceAll("{id}");
        m = NUMBERS.matcher(m).replaceAll("#");
        return m.length() > 200 ? m.substring(0, 200) : m;
    }

    static String fingerprint(String key) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    static String cut(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() <= max ? value : value.substring(0, max);
    }

    private static String blankTo(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim();
    }
}
