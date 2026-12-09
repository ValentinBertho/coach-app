package com.coachrun.service;

import com.coachrun.dto.response.AdminTechResponse;
import com.coachrun.dto.response.AdminTechResponse.ConnectionIssue;
import com.coachrun.dto.response.AdminTechResponse.ProviderHealth;
import com.coachrun.dto.response.AdminTechResponse.RouteTiming;
import com.coachrun.entity.ApiTimingDaily;
import com.coachrun.entity.DeviceConnection;
import com.coachrun.entity.enums.ActivitySource;
import com.coachrun.entity.enums.DeviceProvider;
import com.coachrun.integration.CorosMcpClient;
import com.coachrun.integration.GarminClient;
import com.coachrun.integration.StravaClient;
import com.coachrun.repository.ApiTimingDailyRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Santé technique du back-office : synchros des montres (7) et temps de réponse de l'API (8). */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AdminTechService {

    private static final Duration STALE_AFTER = Duration.ofHours(24);
    private static final int MAX_ISSUES = 100;

    @PersistenceContext
    private EntityManager em;

    private final ClockService clock;
    private final ApiTimingDailyRepository timingRepository;
    private final StravaClient stravaClient;
    private final GarminClient garminClient;
    private final CorosMcpClient corosClient;

    @Value("${app.version:dev}")
    private String version;

    public AdminTechResponse.SyncHealth syncHealth() {
        Instant now = clock.instant();
        List<DeviceConnection> all = em.createQuery(
                "select c from DeviceConnection c join fetch c.athlete a join fetch a.club", DeviceConnection.class)
                .getResultList();
        Map<ActivitySource, Instant> lastActivity = new HashMap<>();
        em.createQuery("select a.source, max(a.createdAt) from Activity a group by a.source", Object[].class)
                .getResultList().forEach(r -> lastActivity.put((ActivitySource) r[0], (Instant) r[1]));

        List<ProviderHealth> providers = new ArrayList<>();
        List<ConnectionIssue> issues = new ArrayList<>();
        for (DeviceProvider p : DeviceProvider.values()) {
            boolean polled = p != DeviceProvider.GARMIN;
            List<DeviceConnection> conns = all.stream().filter(c -> c.getProvider() == p).toList();
            long synced = 0, inError = 0, stale = 0;
            for (DeviceConnection c : conns) {
                boolean error = c.getLastSyncErrorAt() != null
                        && (c.getLastSyncAt() == null || c.getLastSyncErrorAt().isAfter(c.getLastSyncAt()));
                boolean recent = c.getLastSyncAt() != null && c.getLastSyncAt().isAfter(now.minus(STALE_AFTER));
                // Une connexion de moins d'un jour n'a pas encore eu sa première synchro planifiée.
                boolean young = c.getCreatedAt() != null && c.getCreatedAt().isAfter(now.minus(STALE_AFTER));
                boolean isStale = polled && !recent && !young && !error;
                if (recent) synced++;
                if (error) inError++;
                if (isStale) stale++;
                if ((error || isStale) && issues.size() < MAX_ISSUES) {
                    issues.add(new ConnectionIssue(c.getAthlete().getId(),
                            c.getAthlete().getFirstName() + " " + c.getAthlete().getLastName(),
                            c.getAthlete().getClub() != null ? c.getAthlete().getClub().getName() : null,
                            p.name(), c.getCreatedAt(), c.getLastSyncAt(), c.getLastSyncErrorAt(),
                            c.getLastSyncError(), error ? "ERROR" : "STALE"));
                }
            }
            boolean configured = switch (p) {
                case STRAVA -> stravaClient.isConfigured();
                case GARMIN -> garminClient.isConfigured();
                case COROS -> corosClient.isConfigured();
            };
            providers.add(new ProviderHealth(p.name(), configured, conns.size(), synced, inError, stale,
                    lastActivity.get(ActivitySource.valueOf(p.name()))));
        }
        issues.sort(Comparator.comparing(ConnectionIssue::kind)
                .thenComparing(i -> i.lastSyncAt() == null ? Instant.EPOCH : i.lastSyncAt()));
        return new AdminTechResponse.SyncHealth(providers, issues);
    }

    public AdminTechResponse.Timings timings(int days) {
        int span = Math.max(1, Math.min(90, days));
        List<ApiTimingDaily> rows = timingRepository.findByTimingDayGreaterThanEqual(
                clock.today().minusDays(span - 1L));
        String current = version.length() > 32 ? version.substring(0, 32) : version;
        // Version précédente : la plus récente des autres versions vues sur la période.
        String previous = rows.stream()
                .filter(r -> !r.getAppVersion().equals(current))
                .max(Comparator.comparing(ApiTimingDaily::getTimingDay))
                .map(ApiTimingDaily::getAppVersion).orElse(null);

        Map<String, long[]> cur = new LinkedHashMap<>();
        Map<String, long[]> prev = new HashMap<>();
        for (ApiTimingDaily r : rows) {
            String key = r.getMethod() + " " + r.getRoute();
            Map<String, long[]> target = r.getAppVersion().equals(current) ? cur
                    : r.getAppVersion().equals(previous) ? prev : null;
            if (target == null) {
                continue;
            }
            long[] a = target.computeIfAbsent(key, k -> new long[9]);
            a[0] += r.getCalls();
            a[1] += r.getTotalMs();
            a[2] = Math.max(a[2], r.getMaxMs());
            a[3] += r.getServerErrors();
            a[4] += r.getUnder100();
            a[5] += r.getUnder300();
            a[6] += r.getUnder1000();
            a[7] += r.getUnder3000();
            a[8] += r.getOver3000();
        }
        // Avant le premier déploiement mesuré de cette version, on montre la précédente plutôt
        // qu'un écran vide.
        if (cur.isEmpty() && !prev.isEmpty()) {
            cur.putAll(prev);
            prev.clear();
        }
        List<RouteTiming> out = new ArrayList<>();
        long calls = 0;
        for (var e : cur.entrySet()) {
            long[] a = e.getValue();
            if (a[0] == 0) continue;
            calls += a[0];
            String[] mr = e.getKey().split(" ", 2);
            long[] p = prev.get(e.getKey());
            out.add(new RouteTiming(mr[0], mr[1], a[0], a[1] / a[0], a[2], p95(a),
                    (double) (a[7] + a[8]) / a[0], a[3],
                    p != null && p[0] > 0 ? p[1] / p[0] : null));
        }
        out.sort(Comparator.comparingInt((RouteTiming t) -> t.p95Under() == null ? Integer.MAX_VALUE : t.p95Under())
                .reversed().thenComparing(Comparator.comparingLong(RouteTiming::avgMs).reversed()));
        return new AdminTechResponse.Timings(span, current, previous, calls, out);
    }

    /** Borne haute de la tranche qui contient le 95e centile. */
    static Integer p95(long[] a) {
        long target = (long) Math.ceil(a[0] * 0.95);
        long cumulative = 0;
        int[] bounds = {100, 300, 1000, 3000};
        for (int i = 0; i < 4; i++) {
            cumulative += a[4 + i];
            if (cumulative >= target) return bounds[i];
        }
        return null;
    }
}
