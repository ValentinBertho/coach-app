package com.coachrun.service;

import com.coachrun.dto.response.AdminCockpitResponse;
import com.coachrun.dto.response.AdminCockpitResponse.FeedItem;
import com.coachrun.dto.response.AdminCockpitResponse.Kpi;
import com.coachrun.dto.response.AdminCockpitResponse.Point;
import com.coachrun.entity.AdminTarget;
import com.coachrun.entity.enums.AdminAuditAction;
import com.coachrun.entity.enums.ClubOffer;
import com.coachrun.entity.enums.ErrorEventStatus;
import com.coachrun.entity.enums.UserRole;
import com.coachrun.entity.enums.WorkoutStatus;
import com.coachrun.exception.ApiException;
import com.coachrun.repository.AdminTargetRepository;
import com.coachrun.repository.ErrorEventRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.config.CronTask;
import org.springframework.scheduling.config.IntervalTask;
import org.springframework.scheduling.config.ScheduledTask;
import org.springframework.scheduling.config.ScheduledTaskHolder;
import org.springframework.scheduling.config.Task;
import org.springframework.scheduling.config.TaskExecutionOutcome;
import org.springframework.scheduling.support.ScheduledMethodRunnable;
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
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiConsumer;

/**
 * Le cockpit du back-office : six indicateurs clés sur douze semaines, la santé de
 * l'exploitation (erreurs, synchros, tâches planifiées) et le fil des événements récents.
 *
 * <p><b>Les indicateurs suivent le chemin de la valeur</b> : un coach actif planifie, l'athlète
 * fait la séance et répond, de nouveaux coachs arrivent et s'activent, des clubs passent au
 * payant. Les espaces d'essai jetables et les espaces personnels des athlètes sont écartés : ils
 * gonfleraient les chiffres sans rien dire de l'usage réel.</p>
 *
 * <p>Chaque valeur porte sur les 7 derniers jours glissants (30 pour les inscriptions), comparés
 * aux 7 d'avant ; la courbe, elle, est par semaine calendaire, la semaine en cours marquée.</p>
 */
@Service
@RequiredArgsConstructor
public class AdminCockpitService {

    static final int WEEKS = 12;
    private static final List<UserRole> COACH_ROLES = List.of(UserRole.HEAD_COACH, UserRole.COACH);
    private static final List<WorkoutStatus> DONE = List.of(WorkoutStatus.COMPLETED, WorkoutStatus.PARTIAL);
    private static final String TRIAL_DOMAIN = "%.essai.invalid";

    /** Les indicateurs dont on peut fixer une cible. */
    /** Indicateurs sans historique en base : leur courbe vient de la photo hebdomadaire. */
    public static final Set<String> SNAPSHOT_ONLY = Set.of("paid-clubs");

    public static final Set<String> METRICS = Set.of("coaches-active", "athletes-active", "sessions-done",
            "feedback-rate", "new-coaches", "paid-clubs");

    @PersistenceContext
    private EntityManager em;

    private final ClockService clock;
    private final AdminTargetRepository targets;
    private final com.coachrun.repository.KpiSnapshotRepository snapshots;
    private final ErrorEventRepository errorEvents;
    private final AdminTechService tech;
    private final ScheduledTaskMonitor taskMonitor;
    private final ObjectProvider<ScheduledTaskHolder> taskHolders;

    @Value("${app.version:dev}")
    private String version;

    // =========================================================================================
    // Indicateurs
    // =========================================================================================

    @Transactional(readOnly = true)
    public AdminCockpitResponse.Kpis kpis() {
        LocalDate today = clock.today();
        LocalDate thisMonday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        LocalDate firstMonday = thisMonday.minusWeeks(WEEKS - 1L);
        LocalDate from = firstMonday.isBefore(today.minusDays(13)) ? firstMonday : today.minusDays(13);
        Map<String, Double> goals = new HashMap<>();
        targets.findAll().forEach(t -> goals.put(t.getMetric(), t.getTargetValue()));

        List<Kpi> out = new ArrayList<>();
        out.add(coachesActive(from, firstMonday, today, goals));
        out.add(athletesActive(from, firstMonday, today, goals));
        SessionDays sessions = sessionDays(from);
        out.add(sessionsDone(sessions, firstMonday, today, goals));
        out.add(feedbackRate(sessions, firstMonday, today, goals));
        out.add(newCoaches(firstMonday, today, goals));
        List<AdminCockpitResponse.OfferCount> offers = offers();
        out.add(paidClubs(offers, goals, firstMonday, today));
        return new AdminCockpitResponse.Kpis(WEEKS, out, offers);
    }

    private Kpi coachesActive(LocalDate from, LocalDate firstMonday, LocalDate today, Map<String, Double> goals) {
        Set<UUID> coaches = new HashSet<>(em.createQuery(
                        "select u.id from User u where u.role in :roles and lower(u.email) not like :trial", UUID.class)
                .setParameter("roles", COACH_ROLES).setParameter("trial", TRIAL_DOMAIN).getResultList());
        Map<UUID, Set<LocalDate>> days = new HashMap<>();
        userActivityDays(from).forEach((id, d) -> {
            if (coaches.contains(id)) days.put(id, d);
        });
        return distinctKpi("coaches-active", "Coachs actifs", "Coachs venus au moins une fois sur 7 jours.",
                days, firstMonday, today, goals, "/admin/users");
    }

    private Kpi athletesActive(LocalDate from, LocalDate firstMonday, LocalDate today, Map<String, Double> goals) {
        // Une personne, pas une fiche : un athlète a une fiche par espace, et ses sorties sont
        // copiées dans son espace personnel. On compte donc par compte athlète quand il existe.
        Map<UUID, Set<LocalDate>> days = new HashMap<>();
        BiConsumer<UUID, LocalDate> add = (id, d) -> {
            if (id != null && d != null) days.computeIfAbsent(id, k -> new HashSet<>()).add(d);
        };
        em.createQuery("""
                        select coalesce(acc.id, a.id), w.scheduledDate from Workout w join w.athlete a
                        left join a.account acc
                        where w.status in :done and w.scheduledDate >= :from and w.club.trialExpiresAt is null
                        """, Object[].class)
                .setParameter("done", DONE).setParameter("from", from).getResultList()
                .forEach(r -> add.accept((UUID) r[0], (LocalDate) r[1]));
        em.createQuery("""
                        select coalesce(acc.id, a.id), x.activityDate from Activity x join x.athlete a
                        left join a.account acc
                        where x.activityDate >= :from and x.club.trialExpiresAt is null
                        """, Object[].class)
                .setParameter("from", from).getResultList()
                .forEach(r -> add.accept((UUID) r[0], (LocalDate) r[1]));
        Map<UUID, UUID> accountOfUser = new HashMap<>();
        em.createQuery("select acc.user.id, acc.id from AthleteAccount acc where acc.user is not null", Object[].class)
                .getResultList().forEach(r -> accountOfUser.put((UUID) r[0], (UUID) r[1]));
        userActivityDays(from).forEach((userId, d) -> {
            UUID acc = accountOfUser.get(userId);
            if (acc != null) d.forEach(day -> add.accept(acc, day));
        });
        return distinctKpi("athletes-active", "Athlètes actifs",
                "Athlètes avec une séance faite, une sortie importée ou une visite sur 7 jours.",
                days, firstMonday, today, goals, "/admin/athletes");
    }

    private Kpi distinctKpi(String key, String label, String hint, Map<UUID, Set<LocalDate>> days,
                            LocalDate firstMonday, LocalDate today, Map<String, Double> goals, String link) {
        List<Point> points = new ArrayList<>();
        for (int i = 0; i < WEEKS; i++) {
            LocalDate start = firstMonday.plusWeeks(i), end = start.plusDays(6);
            points.add(new Point(start, (double) countIn(days, start, end), !end.isBefore(today)));
        }
        double value = countIn(days, today.minusDays(6), today);
        double previous = countIn(days, today.minusDays(13), today.minusDays(7));
        return new Kpi(key, label, hint, value, previous, "count", goals.get(key), points, null, link);
    }

    private static long countIn(Map<UUID, Set<LocalDate>> days, LocalDate start, LocalDate end) {
        return days.values().stream()
                .filter(set -> set.stream().anyMatch(d -> !d.isBefore(start) && !d.isAfter(end)))
                .count();
    }

    /** Jours de visite par compte : jours d'activité, temps par écran, connexions du journal. */
    private Map<UUID, Set<LocalDate>> userActivityDays(LocalDate from) {
        Map<UUID, Set<LocalDate>> out = new HashMap<>();
        BiConsumer<UUID, LocalDate> add = (id, d) -> {
            if (id != null && d != null) out.computeIfAbsent(id, k -> new HashSet<>()).add(d);
        };
        em.createQuery("select d.userId, d.activityDay from UserActivityDay d where d.activityDay >= :from",
                        Object[].class)
                .setParameter("from", from).getResultList()
                .forEach(r -> add.accept((UUID) r[0], (LocalDate) r[1]));
        em.createQuery("select p.userId, p.day from PageUsageDaily p where p.day >= :from", Object[].class)
                .setParameter("from", from).getResultList()
                .forEach(r -> add.accept((UUID) r[0], (LocalDate) r[1]));
        em.createQuery("select l.actorUserId, l.occurredAt from AdminAuditLog l where l.action = :a and l.occurredAt >= :from",
                        Object[].class)
                .setParameter("a", AdminAuditAction.LOGIN_SUCCEEDED)
                .setParameter("from", from.atStartOfDay(clock.zone()).toInstant())
                .getResultList()
                .forEach(r -> add.accept((UUID) r[0], LocalDate.ofInstant((Instant) r[1], clock.zone())));
        return out;
    }

    /** Par jour : séances prévues, faites, faites avec un retour. */
    private record SessionDays(Map<LocalDate, long[]> byDay) {
        long[] sum(LocalDate start, LocalDate end) {
            long[] s = new long[3];
            byDay.forEach((d, v) -> {
                if (!d.isBefore(start) && !d.isAfter(end)) {
                    s[0] += v[0];
                    s[1] += v[1];
                    s[2] += v[2];
                }
            });
            return s;
        }
    }

    private SessionDays sessionDays(LocalDate from) {
        Map<LocalDate, long[]> byDay = new HashMap<>();
        em.createQuery("""
                        select w.scheduledDate, count(w),
                               sum(case when w.status in :done then 1 else 0 end),
                               sum(case when w.status in :done and (w.rpe is not null or w.feel is not null
                                        or w.athleteComment is not null) then 1 else 0 end)
                        from Workout w
                        where w.scheduledDate >= :from and w.scheduledDate <= :to and w.club.trialExpiresAt is null
                        group by w.scheduledDate
                        """, Object[].class)
                .setParameter("done", DONE).setParameter("from", from).setParameter("to", clock.today())
                .getResultList()
                .forEach(r -> byDay.put((LocalDate) r[0], new long[]{num(r[1]), num(r[2]), num(r[3])}));
        return new SessionDays(byDay);
    }

    private Kpi sessionsDone(SessionDays s, LocalDate firstMonday, LocalDate today, Map<String, Double> goals) {
        List<Point> points = new ArrayList<>();
        for (int i = 0; i < WEEKS; i++) {
            LocalDate start = firstMonday.plusWeeks(i), end = start.plusDays(6);
            long[] v = s.sum(start, end);
            points.add(new Point(start, ratio(v[1], v[0]), !end.isBefore(today)));
        }
        long[] cur = s.sum(today.minusDays(6), today), prev = s.sum(today.minusDays(13), today.minusDays(7));
        return new Kpi("sessions-done", "Séances faites", "Part des séances prévues ces 7 jours qui ont été faites.",
                ratio(cur[1], cur[0]), ratio(prev[1], prev[0]), "percent", goals.get("sessions-done"), points,
                cur[1] + " faites sur " + cur[0] + " prévues", "/admin/insights");
    }

    private Kpi feedbackRate(SessionDays s, LocalDate firstMonday, LocalDate today, Map<String, Double> goals) {
        List<Point> points = new ArrayList<>();
        for (int i = 0; i < WEEKS; i++) {
            LocalDate start = firstMonday.plusWeeks(i), end = start.plusDays(6);
            long[] v = s.sum(start, end);
            points.add(new Point(start, ratio(v[2], v[1]), !end.isBefore(today)));
        }
        long[] cur = s.sum(today.minusDays(6), today), prev = s.sum(today.minusDays(13), today.minusDays(7));
        return new Kpi("feedback-rate", "Retours des athlètes",
                "Part des séances faites avec un ressenti ou un commentaire, sur 7 jours.",
                ratio(cur[2], cur[1]), ratio(prev[2], prev[1]), "percent", goals.get("feedback-rate"), points,
                cur[2] + " retours sur " + cur[1] + " séances faites", "/admin/insights");
    }

    private Kpi newCoaches(LocalDate firstMonday, LocalDate today, Map<String, Double> goals) {
        Instant since = firstMonday.minusDays(60).atStartOfDay(clock.zone()).toInstant();
        List<Object[]> rows = em.createQuery("""
                        select u.createdAt,
                               (select count(a) from Athlete a where a.club = u.club and a.club.personal = false)
                        from User u
                        where u.role in :roles and u.createdAt >= :since and lower(u.email) not like :trial
                        """, Object[].class)
                .setParameter("roles", COACH_ROLES).setParameter("since", since)
                .setParameter("trial", TRIAL_DOMAIN).getResultList();
        List<Point> points = new ArrayList<>();
        for (int i = 0; i < WEEKS; i++) {
            LocalDate start = firstMonday.plusWeeks(i), end = start.plusDays(6);
            long n = rows.stream().map(r -> day((Instant) r[0]))
                    .filter(d -> !d.isBefore(start) && !d.isAfter(end)).count();
            points.add(new Point(start, (double) n, !end.isBefore(today)));
        }
        LocalDate curFrom = today.minusDays(29), prevFrom = today.minusDays(59);
        long cur = 0, prev = 0, activated = 0;
        for (Object[] r : rows) {
            LocalDate d = day((Instant) r[0]);
            if (!d.isBefore(curFrom)) {
                cur++;
                if (num(r[1]) > 0) activated++;
            } else if (!d.isBefore(prevFrom)) {
                prev++;
            }
        }
        return new Kpi("new-coaches", "Nouveaux coachs", "Coachs inscrits sur 30 jours, comparés aux 30 d'avant.",
                (double) cur, (double) prev, "count", goals.get("new-coaches"), points,
                "dont " + activated + " avec un premier athlète", "/admin/insights");
    }

    private List<AdminCockpitResponse.OfferCount> offers() {
        Map<ClubOffer, Long> counts = new EnumMap<>(ClubOffer.class);
        for (ClubOffer o : ClubOffer.values()) counts.put(o, 0L);
        em.createQuery("""
                        select c.offer, count(c) from Club c
                        where c.personal = false and c.trialExpiresAt is null group by c.offer
                        """, Object[].class)
                .getResultList().forEach(r -> counts.put((ClubOffer) r[0], num(r[1])));
        List<AdminCockpitResponse.OfferCount> out = new ArrayList<>();
        counts.forEach((o, n) -> out.add(new AdminCockpitResponse.OfferCount(o.name(), offerLabel(o), n)));
        return out;
    }

    private Kpi paidClubs(List<AdminCockpitResponse.OfferCount> offers, Map<String, Double> goals,
                          LocalDate firstMonday, LocalDate today) {
        long paid = offers.stream().filter(o -> o.offer().equals("PAID")).mapToLong(AdminCockpitResponse.OfferCount::clubs).sum();
        String detail = offers.stream().filter(o -> !o.offer().equals("PAID") && o.clubs() > 0)
                .map(o -> o.label() + " : " + o.clubs()).reduce((a, b) -> a + " · " + b).orElse(null);
        // L'offre n'a pas d'historique en base : la courbe se lit dans les photos du lundi
        // (une par semaine écoulée), et la semaine en cours prend la valeur du jour.
        Map<LocalDate, Double> photos = new HashMap<>();
        snapshots.findByWeekStartGreaterThanEqualOrderByWeekStartAsc(firstMonday).stream()
                .filter(s -> s.getMetric().equals("paid-clubs"))
                .forEach(s -> photos.put(s.getWeekStart(), s.getValue()));
        List<Point> points = new ArrayList<>();
        Double previous = null;
        if (!photos.isEmpty()) {
            for (int i = 0; i < WEEKS; i++) {
                LocalDate start = firstMonday.plusWeeks(i);
                boolean partial = !start.plusDays(6).isBefore(today);
                points.add(new Point(start, partial ? Double.valueOf(paid) : photos.get(start), partial));
            }
            previous = photos.get(firstMonday.plusWeeks(WEEKS - 2L));
        }
        return new Kpi("paid-clubs", "Clubs payants", "Clubs dont l'offre est « payant ». Se règle sur la fiche du club.",
                (double) paid, previous, "count", goals.get("paid-clubs"), points, detail, "/admin/clubs");
    }

    public static String offerLabel(ClubOffer o) {
        return switch (o) {
            case TRIAL -> "Essai";
            case PILOT -> "Pilote";
            case FREE -> "Gratuit";
            case PAID -> "Payant";
        };
    }

    @Transactional
    public void setTarget(String metric, Double value, UUID adminId) {
        if (!METRICS.contains(metric)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Indicateur inconnu : " + metric);
        }
        if (value == null) {
            targets.findByMetric(metric).ifPresent(targets::delete);
            return;
        }
        if (value < 0 || value.isNaN() || value.isInfinite()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "La cible doit être un nombre positif.");
        }
        AdminTarget t = targets.findByMetric(metric).orElseGet(() -> {
            AdminTarget n = new AdminTarget();
            n.setMetric(metric);
            return n;
        });
        t.setTargetValue(value);
        t.setUpdatedBy(adminId);
        targets.save(t);
    }

    // =========================================================================================
    // Exploitation
    // =========================================================================================

    public AdminCockpitResponse.Tasks tasks() {
        List<AdminCockpitResponse.Task> out = new ArrayList<>();
        taskHolders.orderedStream().forEach(holder -> {
            for (ScheduledTask st : holder.getScheduledTasks()) {
                Task task = st.getTask();
                String key = taskKey(task);
                if (key == null) continue;
                TaskExecutionOutcome last = task.getLastExecutionOutcome();
                ScheduledTaskMonitor.Stats s = taskMonitor.get(key);
                out.add(new AdminCockpitResponse.Task(key, schedule(task),
                        last.executionTime(), last.status().name(), st.nextExecution(),
                        s == null ? 0 : s.runs(), s == null ? 0 : s.failures(),
                        s == null ? null : s.lastDurationMs(), s == null ? null : s.maxDurationMs(),
                        s == null ? null : s.lastFailureAt(),
                        s != null && s.lastError() != null ? s.lastError()
                                : last.throwable() != null ? String.valueOf(last.throwable().getMessage()) : null));
            }
        });
        // Les tâches en échec d'abord, puis par nom.
        out.sort(Comparator.comparing((AdminCockpitResponse.Task t) -> !"ERROR".equals(t.lastStatus()))
                .thenComparing(AdminCockpitResponse.Task::key));
        return new AdminCockpitResponse.Tasks(taskMonitor.startedAt(), out);
    }

    /**
     * Clé « Classe.méthode » d'une tâche @Scheduled. Spring enveloppe la méthode dans un
     * Runnable de suivi (privé) dont le {@code toString} renvoie le nom qualifié de la méthode :
     * c'est le seul accès stable, on le découpe.
     */
    static String taskKey(Task task) {
        Runnable r = task.getRunnable();
        if (r instanceof ScheduledMethodRunnable m) {
            return ScheduledTaskMonitor.key(m.getTarget().getClass(), m.getMethod().getName());
        }
        String q = String.valueOf(r);
        int dot = q.lastIndexOf('.');
        if (dot <= 0 || q.contains(" ") || q.contains("@")) return null;
        String type = q.substring(0, dot);
        String simple = type.substring(type.lastIndexOf('.') + 1);
        int proxy = simple.indexOf("$$");
        return (proxy > 0 ? simple.substring(0, proxy) : simple) + "." + q.substring(dot + 1);
    }

    static String schedule(Task task) {
        if (task instanceof CronTask c) {
            return cronLabel(c.getExpression());
        }
        if (task instanceof IntervalTask i) {
            Duration d = i.getIntervalDuration();
            if (d.toHours() >= 1 && d.toMinutesPart() == 0) return "toutes les " + d.toHours() + " h";
            if (d.toMinutes() >= 1 && d.toSecondsPart() == 0) return "toutes les " + d.toMinutes() + " min";
            return "toutes les " + d.toSeconds() + " s";
        }
        return task.toString();
    }

    /** Les formes de cron de l'application en clair ; toute autre forme reste affichée telle quelle. */
    public static String cronLabel(String expression) {
        String[] f = expression.trim().split("\\s+");
        if (f.length != 6 || !f[0].matches("\\d+") || !f[3].equals("*") || !f[4].equals("*")) return expression;
        String sec = f[0], min = f[1], hour = f[2], dow = f[5];
        boolean everyDay = dow.equals("*") || dow.equals("?");
        if (sec.equals("0") && min.matches("\\*/\\d+") && hour.equals("*") && everyDay) {
            return "toutes les " + min.substring(2) + " min";
        }
        if (min.matches("\\d+") && hour.equals("*") && everyDay) {
            return "chaque heure à " + (min.equals("0") ? "pile" : "h" + String.format("%02d", Integer.parseInt(min)));
        }
        if (min.matches("\\d+") && hour.matches("\\d+")) {
            String at = Integer.parseInt(hour) + " h" + (min.equals("0") ? "" : " " + String.format("%02d", Integer.parseInt(min)));
            if (everyDay) return "chaque jour à " + at;
            String day = switch (dow) {
                case "MON", "1" -> "lundi";
                case "TUE", "2" -> "mardi";
                case "WED", "3" -> "mercredi";
                case "THU", "4" -> "jeudi";
                case "FRI", "5" -> "vendredi";
                case "SAT", "6" -> "samedi";
                case "SUN", "0", "7" -> "dimanche";
                default -> null;
            };
            if (day != null) return "le " + day + " à " + at;
        }
        return expression;
    }

    @Transactional(readOnly = true)
    public AdminCockpitResponse.Health health() {
        AdminCockpitResponse.Tasks t = tasks();
        long failing = t.tasks().stream().filter(x -> "ERROR".equals(x.lastStatus())).count();
        long syncIssues;
        try {
            syncIssues = tech.syncHealth().issues().size();
        } catch (RuntimeException e) {
            syncIssues = -1;
        }
        return new AdminCockpitResponse.Health(version, taskMonitor.startedAt(),
                errorEvents.countByStatus(ErrorEventStatus.OPEN),
                errorEvents.countByStatusAndLastSeenAtAfter(ErrorEventStatus.OPEN, clock.instant().minus(Duration.ofHours(24))),
                syncIssues, failing, t.tasks().size());
    }

    // =========================================================================================
    // Fil du jour
    // =========================================================================================

    @Transactional(readOnly = true)
    public List<FeedItem> feed(int hours) {
        Instant since = clock.instant().minus(Math.max(1, Math.min(168, hours)), ChronoUnit.HOURS);
        List<FeedItem> out = new ArrayList<>();
        // Un coach qui s'inscrit crée son espace dans la foulée : une seule ligne, pas deux.
        Set<UUID> signupClubs = new HashSet<>();
        em.createQuery("""
                        select u.id, u.createdAt, u.role, u.fullName, u.email, c.name, c.id from User u left join u.club c
                        where u.createdAt >= :since and u.role <> :admin and lower(u.email) not like :trial
                        """, Object[].class)
                .setParameter("since", since).setParameter("admin", UserRole.PLATFORM_ADMIN)
                .setParameter("trial", TRIAL_DOMAIN).getResultList()
                .forEach(r -> {
                    boolean athlete = r[2] == UserRole.ATHLETE;
                    String who = name((String) r[3], (String) r[4]);
                    String club = (String) r[5];
                    if (!athlete && r[6] != null) signupClubs.add((UUID) r[6]);
                    out.add(new FeedItem((Instant) r[1], athlete ? "SIGNUP_ATHLETE" : "SIGNUP_COACH",
                            (athlete ? "Nouvel athlète inscrit : " : "Nouveau coach inscrit : ") + who,
                            // L'espace créé à l'inscription porte souvent le nom du coach : l'adresse
                            // dit alors davantage.
                            athlete || club == null || club.equalsIgnoreCase(who) ? (String) r[4] : club + " · " + r[4],
                            "/admin/users/" + r[0], (UUID) r[0]));
                });
        em.createQuery("""
                        select c.id, c.createdAt, c.name from Club c
                        where c.createdAt >= :since and c.personal = false and c.trialExpiresAt is null
                        """, Object[].class)
                .setParameter("since", since).getResultList()
                .stream().filter(r -> !signupClubs.contains((UUID) r[0]))
                .forEach(r -> out.add(new FeedItem((Instant) r[1], "CLUB", "Nouvel espace : " + r[2], null,
                        "/admin/clubs/" + r[0], (UUID) r[0])));
        em.createQuery("""
                        select a.id, a.createdAt, a.firstName, a.lastName, c.name from Athlete a join a.club c
                        where a.createdAt >= :since and c.personal = false and c.trialExpiresAt is null
                        """, Object[].class)
                .setParameter("since", since).getResultList()
                .forEach(r -> out.add(new FeedItem((Instant) r[1], "ATHLETE",
                        "Athlète ajouté chez " + r[4], name(join((String) r[2], (String) r[3]), null),
                        "/admin/athletes/" + r[0], (UUID) r[0])));
        em.createQuery("""
                        select d.id, d.createdAt, d.provider, a.firstName, a.lastName from DeviceConnection d join d.athlete a
                        where d.createdAt >= :since and a.club.trialExpiresAt is null
                        """, Object[].class)
                .setParameter("since", since).getResultList()
                .forEach(r -> out.add(new FeedItem((Instant) r[1], "WATCH",
                        "Montre connectée : " + providerLabel(String.valueOf(r[2])),
                        name(join((String) r[3], (String) r[4]), null), "/admin/tech", (UUID) r[0])));
        em.createQuery("select f.id, f.createdAt, f.kind, f.message from BetaFeedback f where f.createdAt >= :since",
                        Object[].class)
                .setParameter("since", since).getResultList()
                .forEach(r -> out.add(new FeedItem((Instant) r[1], "FEEDBACK",
                        "Retour bêta (" + feedbackLabel(String.valueOf(r[2])) + ")", shorten((String) r[3]),
                        "/admin/feedback", (UUID) r[0])));
        em.createQuery("select e.id, e.firstSeenAt, e.title, e.occurrences from ErrorEvent e where e.firstSeenAt >= :since",
                        Object[].class)
                .setParameter("since", since).getResultList()
                .forEach(r -> out.add(new FeedItem((Instant) r[1], "ERROR", "Nouvelle erreur", shorten((String) r[2]),
                        "/admin/errors", (UUID) r[0])));
        out.sort(Comparator.comparing(FeedItem::at).reversed());
        return out.size() > 40 ? out.subList(0, 40) : out;
    }

    // =========================================================================================

    private LocalDate day(Instant i) {
        return LocalDate.ofInstant(i, clock.zone());
    }

    private static long num(Object o) {
        return o == null ? 0 : ((Number) o).longValue();
    }

    private static Double ratio(long part, long whole) {
        return whole == 0 ? null : (double) part / whole;
    }

    private static String name(String fullName, String fallback) {
        return fullName != null && !fullName.isBlank() ? fullName.trim() : fallback;
    }

    private static String join(String a, String b) {
        return ((a == null ? "" : a) + " " + (b == null ? "" : b)).trim();
    }

    private static String shorten(String s) {
        if (s == null) return null;
        String one = s.replaceAll("\\s+", " ").trim();
        return one.length() > 120 ? one.substring(0, 119) + "…" : one;
    }

    private static String providerLabel(String p) {
        return switch (p) {
            case "STRAVA" -> "Strava";
            case "GARMIN" -> "Garmin";
            case "COROS" -> "COROS";
            default -> p;
        };
    }

    private static String feedbackLabel(String k) {
        return switch (k) {
            case "BUG" -> "bug";
            case "IDEA" -> "idée";
            case "QUESTION" -> "question";
            default -> k.toLowerCase();
        };
    }
}
