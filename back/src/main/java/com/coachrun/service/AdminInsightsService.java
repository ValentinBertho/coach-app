package com.coachrun.service;

import com.coachrun.dto.response.AdminInsightsResponse;
import com.coachrun.dto.response.AdminInsightsResponse.CoachAtRisk;
import com.coachrun.dto.response.AdminInsightsResponse.CoachUnplanned;
import com.coachrun.dto.response.AdminInsightsResponse.Cohort;
import com.coachrun.dto.response.AdminInsightsResponse.Feature;
import com.coachrun.dto.response.AdminInsightsResponse.FunnelStep;
import com.coachrun.dto.response.AdminInsightsResponse.PersonRef;
import com.coachrun.dto.response.AdminInsightsResponse.UnplannedAthlete;
import com.coachrun.entity.Athlete;
import com.coachrun.entity.User;
import com.coachrun.entity.enums.AdminAuditAction;
import com.coachrun.entity.enums.AthleteStatus;
import com.coachrun.entity.enums.CoachProfileStatus;
import com.coachrun.entity.enums.UserRole;
import com.coachrun.entity.enums.UserStatus;
import com.coachrun.entity.enums.WorkoutStatus;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * Indicateurs de pilotage : activation des coachs, rétention, adoption des fonctions, comptes à
 * relancer, athlètes sans plan, taux de retour.
 *
 * <p><b>Lu, jamais écrit.</b> Tout se calcule depuis les données du produit (comptes, athlètes,
 * séances, connexions) ; rien n'est ajouté pour l'occasion, sauf les jours d'activité qui
 * alimentent la rétention. Les volumes de la bêta permettent de calculer à la demande : quand ils
 * ne le permettront plus, c'est ici qu'on mettra un cache, pas dans chaque écran.</p>
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AdminInsightsService {

    /** Au-delà, un coach est « inactif ». */
    static final int INACTIVE_DAYS = 14;
    /** Horizon de planification attendu : la semaine qui vient. */
    static final int PLAN_HORIZON_DAYS = 7;
    private static final int STUCK_LIMIT = 20;
    private static final List<UserRole> COACH_ROLES = List.of(UserRole.HEAD_COACH, UserRole.COACH);

    @PersistenceContext
    private EntityManager em;

    private final ClockService clock;

    // =========================================================================================
    // 1. Entonnoir d'activation
    // =========================================================================================

    public AdminInsightsResponse.Funnel funnel(int days) {
        int span = Math.max(7, Math.min(730, days));
        Instant since = clock.instant().minus(span, ChronoUnit.DAYS);
        List<User> coaches = em.createQuery("""
                        select u from User u
                        where u.role in :roles and u.createdAt >= :since
                        order by u.createdAt desc
                        """, User.class)
                .setParameter("roles", COACH_ROLES)
                .setParameter("since", since)
                .getResultList();

        Set<UUID> withAthlete = idSet("select distinct c.id from Athlete a join a.coaches c");
        Set<UUID> withPlan = idSet("""
                select distinct c.id from Workout w join w.athlete a join a.coaches c
                where w.createdByAthlete = false
                """);
        withPlan.addAll(idSet("select distinct c.id from ScheduledStrengthSession s join s.athlete a join a.coaches c"));
        Set<UUID> withFeedback = idSet("""
                select distinct c.id from Workout w join w.athlete a join a.coaches c
                where w.rpe is not null or w.feel is not null or w.athleteComment is not null
                """);
        Instant weekAgo = clock.instant().minus(7, ChronoUnit.DAYS);

        record Step(String key, String label, String hint, Predicate<User> test) {
        }
        List<Step> steps = List.of(
                new Step("registered", "Inscrits", "Comptes coach créés sur la période.", u -> true),
                new Step("verified", "E-mail confirmé", "Le lien de confirmation a été suivi.", User::isEmailVerified),
                new Step("athlete", "Premier athlète", "Au moins un athlète suivi.", u -> withAthlete.contains(u.getId())),
                new Step("plan", "Première séance planifiée", "Au moins une séance prescrite à un athlète.",
                        u -> withPlan.contains(u.getId())),
                new Step("feedback", "Premier retour d'athlète", "Un athlète a renseigné un ressenti ou un commentaire.",
                        u -> withFeedback.contains(u.getId())),
                new Step("active", "Actif cette semaine", "Venu dans les 7 derniers jours.",
                        u -> u.getLastSeenAt() != null && u.getLastSeenAt().isAfter(weekAgo)));

        List<FunnelStep> out = new ArrayList<>();
        List<User> remaining = coaches;
        for (Step step : steps) {
            List<User> passed = remaining.stream().filter(step.test()).toList();
            List<PersonRef> stuck = remaining.stream().filter(step.test().negate())
                    .limit(STUCK_LIMIT).map(AdminInsightsService::ref).toList();
            out.add(new FunnelStep(step.key(), step.label(), step.hint(), passed.size(), stuck));
            remaining = passed;
        }
        return new AdminInsightsResponse.Funnel(span, coaches.size(), out);
    }

    // =========================================================================================
    // 2. Cohortes de rétention
    // =========================================================================================

    /**
     * Une cohorte par semaine d'inscription (lundi), sur {@code weeks} semaines. La semaine k est
     * « active » si le compte a eu au moins un jour d'activité dans cette semaine-là.
     *
     * <p>Jours d'activité : la table dédiée, complétée par les connexions du journal d'audit et le
     * temps par écran — la table n'existe que depuis la 0.7.0, les connexions remontent plus loin.</p>
     *
     * @param role {@code COACH}, {@code ATHLETE} ou {@code ALL}
     */
    public AdminInsightsResponse.Cohorts cohorts(String role, int weeks) {
        int span = Math.max(4, Math.min(26, weeks));
        LocalDate today = clock.today();
        LocalDate thisMonday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        LocalDate firstMonday = thisMonday.minusWeeks(span - 1L);
        Instant from = firstMonday.atStartOfDay(clock.zone()).toInstant();

        List<UserRole> roles = switch (role == null ? "ALL" : role) {
            case "COACH" -> COACH_ROLES;
            case "ATHLETE" -> List.of(UserRole.ATHLETE);
            default -> List.of(UserRole.HEAD_COACH, UserRole.COACH, UserRole.ATHLETE);
        };
        List<Object[]> users = em.createQuery(
                        "select u.id, u.createdAt from User u where u.role in :roles and u.createdAt >= :from",
                        Object[].class)
                .setParameter("roles", roles).setParameter("from", from).getResultList();

        Map<UUID, Set<LocalDate>> activeWeeks = activeWeeksSince(firstMonday);
        Map<LocalDate, List<UUID>> byWeek = new LinkedHashMap<>();
        for (LocalDate m = firstMonday; !m.isAfter(thisMonday); m = m.plusWeeks(1)) {
            byWeek.put(m, new ArrayList<>());
        }
        for (Object[] row : users) {
            LocalDate created = LocalDate.ofInstant((Instant) row[1], clock.zone());
            LocalDate monday = created.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
            byWeek.computeIfAbsent(monday, k -> new ArrayList<>()).add((UUID) row[0]);
        }

        List<Cohort> cohorts = new ArrayList<>();
        byWeek.forEach((monday, ids) -> {
            List<Double> retention = new ArrayList<>();
            for (int k = 1; k <= 8; k++) {
                LocalDate week = monday.plusWeeks(k);
                if (week.isAfter(thisMonday)) {
                    retention.add(null);
                    continue;
                }
                long active = ids.stream()
                        .filter(id -> activeWeeks.getOrDefault(id, Set.of()).contains(week))
                        .count();
                retention.add(ids.isEmpty() ? null : (double) active / ids.size());
            }
            cohorts.add(new Cohort(monday, ids.size(), retention));
        });
        java.util.Collections.reverse(cohorts);
        return new AdminInsightsResponse.Cohorts(role == null ? "ALL" : role, span, cohorts);
    }

    /** Pour chaque compte, les lundis des semaines où il a été actif. */
    private Map<UUID, Set<LocalDate>> activeWeeksSince(LocalDate firstMonday) {
        Map<UUID, Set<LocalDate>> out = new HashMap<>();
        java.util.function.BiConsumer<UUID, LocalDate> add = (id, day) -> {
            if (id != null && day != null) {
                out.computeIfAbsent(id, k -> new HashSet<>())
                        .add(day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)));
            }
        };
        em.createQuery("select d.userId, d.activityDay from UserActivityDay d where d.activityDay >= :since",
                        Object[].class)
                .setParameter("since", firstMonday).getResultList()
                .forEach(r -> add.accept((UUID) r[0], (LocalDate) r[1]));
        em.createQuery("select p.userId, p.day from PageUsageDaily p where p.day >= :since", Object[].class)
                .setParameter("since", firstMonday).getResultList()
                .forEach(r -> add.accept((UUID) r[0], (LocalDate) r[1]));
        em.createQuery("""
                        select l.actorUserId, l.occurredAt from AdminAuditLog l
                        where l.action = :action and l.occurredAt >= :since
                        """, Object[].class)
                .setParameter("action", AdminAuditAction.LOGIN_SUCCEEDED)
                .setParameter("since", firstMonday.atStartOfDay(clock.zone()).toInstant())
                .getResultList()
                .forEach(r -> add.accept((UUID) r[0], LocalDate.ofInstant((Instant) r[1], clock.zone())));
        return out;
    }

    // =========================================================================================
    // 3. Adoption des fonctions
    // =========================================================================================

    /**
     * Part des espaces actifs (au moins un athlète actif) qui se sont servis de chaque fonction
     * sur la période. Mesuré par espace et non par coach : un groupe ou un test appartient au club.
     */
    public AdminInsightsResponse.Adoption adoption(int days) {
        int span = Math.max(7, Math.min(365, days));
        Instant since = clock.instant().minus(span, ChronoUnit.DAYS);
        Set<UUID> active = idSet("select distinct a.club.id from Athlete a where a.status = :s",
                Map.of("s", AthleteStatus.ACTIVE));

        record F(String key, String label, String hint, String jpql, Map<String, Object> params) {
        }
        List<F> features = List.of(
                new F("plans", "Séances de course prescrites", "Au moins une séance créée par le coach.",
                        "select distinct w.club.id from Workout w where w.createdByAthlete = false and w.createdAt >= :since",
                        Map.of()),
                new F("strength", "Renfo planifiée", "Au moins une séance de renforcement planifiée.",
                        "select distinct s.club.id from ScheduledStrengthSession s where s.createdAt >= :since", Map.of()),
                new F("groups", "Groupes", "Au moins un groupe créé ou modifié.",
                        "select distinct g.club.id from TrainingGroup g where g.updatedAt >= :since", Map.of()),
                new F("messages", "Messagerie", "Au moins un message échangé.",
                        "select distinct m.club.id from Message m where m.createdAt >= :since", Map.of()),
                new F("feedback", "Retours de séance", "Un athlète a renseigné un ressenti ou un commentaire.",
                        "select distinct w.club.id from Workout w where w.updatedAt >= :since "
                                + "and (w.rpe is not null or w.feel is not null or w.athleteComment is not null)",
                        Map.of()),
                new F("watches", "Montres connectées", "Strava, Garmin ou COROS branché par un athlète.",
                        "select distinct c.athlete.club.id from DeviceConnection c", Map.of()),
                new F("lactate", "Tests lactate", "Au moins un test enregistré.",
                        "select distinct t.club.id from LactateTest t where t.createdAt >= :since", Map.of()),
                new F("races", "Objectifs de course", "Au moins un objectif saisi.",
                        "select distinct r.club.id from RaceObjective r where r.createdAt >= :since", Map.of()),
                new F("profile", "Fiche publique", "Fiche coach publiée dans l'annuaire.",
                        "select distinct p.coach.club.id from CoachProfile p where p.status = :published and p.coach.club is not null",
                        Map.of("published", CoachProfileStatus.PUBLISHED)));

        List<Feature> out = new ArrayList<>();
        for (F f : features) {
            Map<String, Object> params = new HashMap<>(f.params());
            if (f.jpql().contains(":since")) {
                params.put("since", since);
            }
            Set<UUID> using = idSet(f.jpql(), params);
            using.retainAll(active);
            out.add(new Feature(f.key(), f.label(), f.hint(), using.size(), active.size()));
        }
        out.sort(Comparator.comparingLong(Feature::clubs).reversed());
        return new AdminInsightsResponse.Adoption(span, active.size(), out);
    }

    // =========================================================================================
    // 4. Coachs à risque
    // =========================================================================================

    public List<CoachAtRisk> coachesAtRisk() {
        Instant now = clock.instant();
        LocalDate today = clock.today();
        List<User> coaches = em.createQuery("""
                        select u from User u left join fetch u.club
                        where u.role in :roles and u.status = :active
                        """, User.class)
                .setParameter("roles", COACH_ROLES).setParameter("active", UserStatus.ACTIVE)
                .getResultList();

        Map<UUID, Set<UUID>> activeAthletes = coachAthletes();
        Set<UUID> planned = plannedAthletes(today, today.plusDays(PLAN_HORIZON_DAYS));

        List<CoachAtRisk> out = new ArrayList<>();
        for (User u : coaches) {
            Set<UUID> athletes = activeAthletes.getOrDefault(u.getId(), Set.of());
            long plannedCount = athletes.stream().filter(planned::contains).count();
            List<String> reasons = new ArrayList<>();
            if (u.getLastSeenAt() == null
                    || u.getLastSeenAt().isBefore(now.minus(Duration.ofDays(INACTIVE_DAYS)))) {
                reasons.add("INACTIVE");
            }
            if (!athletes.isEmpty() && plannedCount == 0) {
                reasons.add("NO_PLAN");
            }
            if (athletes.isEmpty() && u.getCreatedAt() != null
                    && u.getCreatedAt().isBefore(now.minus(Duration.ofDays(7)))) {
                reasons.add("NO_ATHLETE");
            }
            if (!reasons.isEmpty()) {
                out.add(new CoachAtRisk(u.getId(), u.getFullName(), u.getEmail(),
                        u.getClub() != null ? u.getClub().getName() : null,
                        u.getLastSeenAt(), u.getCreatedAt(), athletes.size(), plannedCount, reasons));
            }
        }
        // Les coachs qui ont des athlètes d'abord : ce sont eux qu'on perd avec leur groupe.
        out.sort(Comparator.comparingLong((CoachAtRisk c) -> -c.activeAthletes())
                .thenComparingInt(c -> -c.reasons().size())
                .thenComparing(c -> c.lastSeenAt() == null ? Instant.EPOCH : c.lastSeenAt()));
        return out;
    }

    // =========================================================================================
    // 5. Athlètes sans plan
    // =========================================================================================

    public List<CoachUnplanned> unplannedAthletes() {
        LocalDate today = clock.today();
        Set<UUID> planned = plannedAthletes(today, today.plusDays(PLAN_HORIZON_DAYS));
        List<Object[]> rows = em.createQuery("""
                        select c.id, c.fullName, c.email, a from Athlete a join a.coaches c join fetch a.club
                        where a.status = :active and c.status = :userActive
                        """, Object[].class)
                .setParameter("active", AthleteStatus.ACTIVE)
                .setParameter("userActive", UserStatus.ACTIVE)
                .getResultList();

        Map<UUID, LocalDate> lastPlanned = new HashMap<>();
        em.createQuery("select w.athlete.id, max(w.scheduledDate) from Workout w group by w.athlete.id",
                        Object[].class)
                .getResultList().forEach(r -> lastPlanned.put((UUID) r[0], (LocalDate) r[1]));

        Map<UUID, CoachUnplannedBuilder> byCoach = new LinkedHashMap<>();
        for (Object[] r : rows) {
            Athlete a = (Athlete) r[3];
            CoachUnplannedBuilder b = byCoach.computeIfAbsent((UUID) r[0],
                    k -> new CoachUnplannedBuilder((UUID) r[0], (String) r[1], (String) r[2]));
            b.active++;
            if (!planned.contains(a.getId())) {
                b.athletes.add(new UnplannedAthlete(a.getId(), a.getFirstName() + " " + a.getLastName(),
                        a.getClub() != null ? a.getClub().getName() : null, lastPlanned.get(a.getId())));
            }
        }
        return byCoach.values().stream()
                .filter(b -> !b.athletes.isEmpty())
                .map(b -> new CoachUnplanned(b.id, b.name, b.email, b.active,
                        b.athletes.stream().sorted(Comparator.comparing(UnplannedAthlete::name)).toList()))
                .sorted(Comparator.comparingInt((CoachUnplanned c) -> c.athletes().size()).reversed())
                .toList();
    }

    private static final class CoachUnplannedBuilder {
        final UUID id;
        final String name;
        final String email;
        long active;
        final List<UnplannedAthlete> athletes = new ArrayList<>();

        CoachUnplannedBuilder(UUID id, String name, String email) {
            this.id = id;
            this.name = name;
            this.email = email;
        }
    }

    // =========================================================================================
    // 6. Taux de retour
    // =========================================================================================

    public AdminInsightsResponse.FeedbackRate feedbackRate(int days) {
        int span = Math.max(7, Math.min(365, days));
        LocalDate today = clock.today();
        List<Object[]> rows = em.createQuery("""
                        select w.club.id, w.club.name, count(w),
                               sum(case when w.rpe is not null or w.feel is not null or w.athleteComment is not null
                                        then 1 else 0 end)
                        from Workout w
                        where w.status in :done and w.scheduledDate between :from and :to
                        group by w.club.id, w.club.name
                        """, Object[].class)
                .setParameter("done", List.of(WorkoutStatus.COMPLETED, WorkoutStatus.PARTIAL))
                .setParameter("from", today.minusDays(span))
                .setParameter("to", today)
                .getResultList();
        List<AdminInsightsResponse.ClubFeedback> clubs = rows.stream()
                .map(r -> new AdminInsightsResponse.ClubFeedback((UUID) r[0], (String) r[1],
                        ((Number) r[2]).longValue(), r[3] == null ? 0 : ((Number) r[3]).longValue()))
                .sorted(Comparator.comparingLong(AdminInsightsResponse.ClubFeedback::done).reversed())
                .toList();
        long done = clubs.stream().mapToLong(AdminInsightsResponse.ClubFeedback::done).sum();
        long with = clubs.stream().mapToLong(AdminInsightsResponse.ClubFeedback::withFeedback).sum();
        return new AdminInsightsResponse.FeedbackRate(span, done, with, clubs);
    }

    // =========================================================================================
    // Outils
    // =========================================================================================

    /** Athlètes actifs par coach (relation « coachs » de la fiche). */
    Map<UUID, Set<UUID>> coachAthletes() {
        Map<UUID, Set<UUID>> out = new HashMap<>();
        em.createQuery("select c.id, a.id from Athlete a join a.coaches c where a.status = :s", Object[].class)
                .setParameter("s", AthleteStatus.ACTIVE).getResultList()
                .forEach(r -> out.computeIfAbsent((UUID) r[0], k -> new HashSet<>()).add((UUID) r[1]));
        return out;
    }

    /** Athlètes qui ont au moins une séance (course ou renfo) entre deux dates incluses. */
    Set<UUID> plannedAthletes(LocalDate from, LocalDate to) {
        Set<UUID> out = idSet("select distinct w.athlete.id from Workout w where w.scheduledDate between :f and :t",
                Map.of("f", from, "t", to));
        out.addAll(idSet("select distinct s.athlete.id from ScheduledStrengthSession s "
                + "where s.scheduledDate between :f and :t", Map.of("f", from, "t", to)));
        return out;
    }

    private Set<UUID> idSet(String jpql) {
        return idSet(jpql, Map.of());
    }

    private Set<UUID> idSet(String jpql, Map<String, Object> params) {
        var q = em.createQuery(jpql, UUID.class);
        params.forEach(q::setParameter);
        Set<UUID> out = new HashSet<>(q.getResultList());
        out.remove(null);
        return out;
    }

    private static PersonRef ref(User u) {
        return new PersonRef(u.getId(), u.getFullName(), u.getEmail());
    }
}
