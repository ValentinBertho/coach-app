package com.coachrun.service;

import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationHandler;
import org.springframework.scheduling.support.ScheduledTaskObservationContext;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Compte, pour chaque tâche planifiée, ses exécutions, ses échecs et sa durée.
 *
 * <p>Branché sur l'observation que Spring pose sur chaque {@code @Scheduled} : aucune tâche n'a
 * à le savoir. Tenu en mémoire (depuis le dernier démarrage) : une écriture en base par exécution
 * coûterait plus que la tâche elle-même pour celles qui tournent toutes les dix secondes.</p>
 */
@Component
public class ScheduledTaskMonitor implements ObservationHandler<ScheduledTaskObservationContext> {

    private static final String START = ScheduledTaskMonitor.class.getName() + ".start";

    /** Exécutions d'une tâche depuis le démarrage. */
    public record Stats(long runs, long failures, long lastDurationMs, long maxDurationMs,
                        Instant lastFailureAt, String lastError) {
    }

    private final Map<String, Stats> stats = new ConcurrentHashMap<>();
    private final Instant startedAt = Instant.now();

    @Override
    public boolean supportsContext(Observation.Context context) {
        return context instanceof ScheduledTaskObservationContext;
    }

    @Override
    public void onStart(ScheduledTaskObservationContext context) {
        context.put(START, System.nanoTime());
    }

    @Override
    public void onStop(ScheduledTaskObservationContext context) {
        Long start = context.get(START);
        long ms = start == null ? 0 : (System.nanoTime() - start) / 1_000_000;
        Throwable error = context.getError();
        String key = key(context);
        stats.merge(key, new Stats(1, error == null ? 0 : 1, ms, ms,
                        error == null ? null : Instant.now(), error == null ? null : message(error)),
                (a, b) -> new Stats(a.runs() + 1, a.failures() + b.failures(), b.lastDurationMs(),
                        Math.max(a.maxDurationMs(), b.maxDurationMs()),
                        b.lastFailureAt() != null ? b.lastFailureAt() : a.lastFailureAt(),
                        b.lastError() != null ? b.lastError() : a.lastError()));
    }

    public Stats get(String key) {
        return stats.get(key);
    }

    public Instant startedAt() {
        return startedAt;
    }

    /** « NomDeClasse.méthode », la même clé que celle de la liste des tâches. */
    public static String key(Class<?> type, String method) {
        String name = type.getSimpleName();
        int proxy = name.indexOf("$$");
        return (proxy > 0 ? name.substring(0, proxy) : name) + "." + method;
    }

    private static String key(ScheduledTaskObservationContext context) {
        return key(context.getTargetClass(), context.getMethod().getName());
    }

    private static String message(Throwable error) {
        String m = error.getClass().getSimpleName() + (error.getMessage() == null ? "" : " : " + error.getMessage());
        return m.length() > 300 ? m.substring(0, 300) : m;
    }
}
