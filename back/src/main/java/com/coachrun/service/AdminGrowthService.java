package com.coachrun.service;

import com.coachrun.dto.response.AdminCockpitResponse;
import com.coachrun.dto.response.AdminGrowthResponse;
import com.coachrun.entity.KpiSnapshot;
import com.coachrun.entity.enums.UserRole;
import com.coachrun.entity.enums.UserStatus;
import com.coachrun.repository.FunnelCounterRepository;
import com.coachrun.repository.KpiSnapshotRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Croissance : photo hebdomadaire des indicateurs, origine des inscriptions, conversion des essais.
 */
@Service
@RequiredArgsConstructor
public class AdminGrowthService {

    private static final String TRIAL_DOMAIN = "%.essai.invalid";

    /** Indicateurs photographiés, dans l'ordre d'affichage : clé, libellé, unité. */
    static final Map<String, String[]> METRICS = new LinkedHashMap<>();

    static {
        METRICS.put("coaches-active", new String[]{"Coachs actifs", "count"});
        METRICS.put("athletes-active", new String[]{"Athlètes actifs", "count"});
        METRICS.put("sessions-done", new String[]{"Séances faites", "percent"});
        METRICS.put("feedback-rate", new String[]{"Retours des athlètes", "percent"});
        METRICS.put("new-coaches", new String[]{"Nouveaux coachs", "count"});
        METRICS.put("paid-clubs", new String[]{"Clubs payants", "count"});
        METRICS.put("coaches-total", new String[]{"Coachs inscrits", "count"});
        METRICS.put("athletes-total", new String[]{"Athlètes inscrits", "count"});
        METRICS.put("clubs-total", new String[]{"Clubs", "count"});
    }

    @PersistenceContext
    private EntityManager em;

    private final AdminCockpitService cockpit;
    private final KpiSnapshotRepository snapshots;
    private final FunnelCounterRepository counters;
    private final ClockService clock;

    // =========================================================================================
    // Photo hebdomadaire
    // =========================================================================================

    /**
     * Photographie la semaine écoulée (du lundi au dimanche). Les courbes du cockpit, recalculées
     * depuis la base, remplissent aussi les semaines passées encore absentes : la première photo
     * part ainsi avec 11 semaines d'historique. Une semaine déjà photographiée n'est pas réécrite.
     *
     * @return le nombre de valeurs ajoutées
     */
    @Transactional
    public int snapshot() {
        LocalDate lastMonday = clock.today().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).minusWeeks(1);
        int added = 0;
        for (AdminCockpitResponse.Kpi k : cockpit.kpis().kpis()) {
            if (AdminCockpitService.SNAPSHOT_ONLY.contains(k.key())) {
                // Sans historique en base (clubs payants) : la valeur du jour vaut pour la semaine
                // qui s'achève. Sa courbe, dans le cockpit, se lit dans ces photos.
                added += put(lastMonday, k.key(), k.value());
                continue;
            }
            for (AdminCockpitResponse.Point p : k.points()) {
                if (!p.partial() && !p.weekStart().isAfter(lastMonday)) {
                    added += put(p.weekStart(), k.key(), p.value());
                }
            }
        }
        added += put(lastMonday, "coaches-total", (double) em.createQuery("""
                        select count(u) from User u where u.role in :roles and u.status = :active
                          and lower(u.email) not like :trial
                        """, Long.class)
                .setParameter("roles", List.of(UserRole.HEAD_COACH, UserRole.COACH))
                .setParameter("active", UserStatus.ACTIVE).setParameter("trial", TRIAL_DOMAIN)
                .getSingleResult());
        added += put(lastMonday, "athletes-total", (double) em.createQuery("""
                        select count(u) from User u where u.role = :role and u.status = :active
                          and lower(u.email) not like :trial
                        """, Long.class)
                .setParameter("role", UserRole.ATHLETE).setParameter("active", UserStatus.ACTIVE)
                .setParameter("trial", TRIAL_DOMAIN).getSingleResult());
        added += put(lastMonday, "clubs-total", (double) em.createQuery(
                        "select count(c) from Club c where c.personal = false and c.trialExpiresAt is null", Long.class)
                .getSingleResult());
        return added;
    }

    private int put(LocalDate week, String metric, Double value) {
        if (snapshots.findByWeekStartAndMetric(week, metric).isPresent()) {
            return 0;
        }
        KpiSnapshot s = new KpiSnapshot();
        s.setWeekStart(week);
        s.setMetric(metric);
        s.setValue(value);
        snapshots.save(s);
        return 1;
    }

    /** Historique semaine par semaine, du plus ancien au plus récent. */
    @Transactional(readOnly = true)
    public AdminGrowthResponse.History history(int weeks) {
        int n = Math.max(4, Math.min(104, weeks));
        LocalDate lastMonday = clock.today().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).minusWeeks(1);
        LocalDate first = lastMonday.minusWeeks(n - 1L);
        Map<String, Map<LocalDate, Double>> byMetric = new HashMap<>();
        for (KpiSnapshot s : snapshots.findByWeekStartGreaterThanEqualOrderByWeekStartAsc(first)) {
            byMetric.computeIfAbsent(s.getMetric(), k -> new HashMap<>()).put(s.getWeekStart(), s.getValue());
        }
        // On ne montre que les semaines où l'on a au moins une photo : un tableau de 52 colonnes
        // vides la première semaine n'apprend rien.
        List<LocalDate> all = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            LocalDate w = first.plusWeeks(i);
            if (byMetric.values().stream().anyMatch(m -> m.containsKey(w))) {
                all.add(w);
            }
        }
        List<AdminGrowthResponse.MetricHistory> metrics = new ArrayList<>();
        METRICS.forEach((key, meta) -> {
            Map<LocalDate, Double> values = byMetric.getOrDefault(key, Map.of());
            metrics.add(new AdminGrowthResponse.MetricHistory(key, meta[0], meta[1],
                    all.stream().map(values::get).toList()));
        });
        return new AdminGrowthResponse.History(all, metrics);
    }

    // =========================================================================================
    // Origine des inscriptions et essais
    // =========================================================================================

    @Transactional(readOnly = true)
    public AdminGrowthResponse.Sources sources(int days) {
        int d = Math.max(7, Math.min(365, days));
        LocalDate from = clock.today().minusDays(d - 1L);
        Instant since = from.atStartOfDay(clock.zone()).toInstant();
        List<Object[]> rows = em.createQuery("""
                        select u.signupSource, u.role, count(u) from User u
                        where u.createdAt >= :since and u.role <> :admin and lower(u.email) not like :trial
                        group by u.signupSource, u.role
                        """, Object[].class)
                .setParameter("since", since).setParameter("admin", UserRole.PLATFORM_ADMIN)
                .setParameter("trial", TRIAL_DOMAIN).getResultList();
        Map<String, long[]> bySource = new LinkedHashMap<>();
        long coaches = 0, athletes = 0, trialSignups = 0;
        for (Object[] r : rows) {
            String source = (String) r[0];
            boolean athlete = r[1] == UserRole.ATHLETE;
            long n = ((Number) r[2]).longValue();
            long[] c = bySource.computeIfAbsent(source == null ? "" : source, k -> new long[2]);
            c[athlete ? 1 : 0] += n;
            if (athlete) athletes += n;
            else coaches += n;
            if (SignupSource.TRIAL.equals(source) && !athlete) trialSignups += n;
        }
        List<AdminGrowthResponse.SourceCount> sources = bySource.entrySet().stream()
                .map(e -> new AdminGrowthResponse.SourceCount(e.getKey().isEmpty() ? null : e.getKey(),
                        SignupSource.label(e.getKey().isEmpty() ? null : e.getKey()), e.getValue()[0], e.getValue()[1]))
                .sorted((a, b) -> Long.compare(b.coaches() + b.athletes(), a.coaches() + a.athletes()))
                .toList();
        long trials = counters.sumSince(FunnelCounterService.TRIAL_STARTED, from);
        LocalDate countingSince = em.createQuery("select min(c.day) from FunnelCounter c where c.kind = :k", LocalDate.class)
                .setParameter("k", FunnelCounterService.TRIAL_STARTED).getSingleResult();
        Double conversion = trials == 0 ? null : (double) trialSignups / trials;
        return new AdminGrowthResponse.Sources(d, coaches, athletes, sources, trials, trialSignups, conversion,
                countingSince);
    }
}
