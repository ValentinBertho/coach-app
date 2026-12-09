package com.coachrun.service;

import com.coachrun.dto.request.PageUsageReportRequest;
import com.coachrun.dto.response.AdminPageUsageResponse;
import com.coachrun.entity.PageUsageDaily;
import com.coachrun.entity.User;
import com.coachrun.entity.enums.UserRole;
import com.coachrun.repository.PageUsageDailyRepository;
import com.coachrun.repository.UserRepository;
import com.coachrun.security.AuthPrincipal;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Temps passé par écran : réception des lots envoyés par le navigateur, et lecture pour le
 * back-office.
 *
 * <h2>L'approche retenue, et pourquoi elle est mesurée</h2>
 *
 * <p>La bêta a de vrais utilisateurs ; mesurer ce qu'ils font est un traitement de données
 * personnelles (intérêt légitime : améliorer le produit). On en prend donc le strict nécessaire :</p>
 * <ul>
 *   <li>le <b>modèle</b> de route, jamais l'URL — aucun identifiant d'athlète ni de séance ;</li>
 *   <li>un cumul par jour, pas un parcours horodaté ;</li>
 *   <li>rien dans le navigateur (ni cookie ni stockage) : le compteur vit en mémoire ;</li>
 *   <li>ni comptes d'administration, ni sessions empruntées (sinon le support fausse tout) ;</li>
 *   <li>purge à 90 jours ({@link com.coachrun.scheduler.PageUsagePurgeScheduler}), et cascade
 *       à la suppression du compte.</li>
 * </ul>
 * <p>La politique de confidentialité le dit (section « Mesure d'usage »).</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class PageUsageService {

    /** Au-delà, la période déborde de la rétention et la page mentirait par omission. */
    static final int MAX_DAYS = 90;
    /** Le classement par compte s'arrête là : au-delà, c'est la recherche qui sert. */
    private static final int MAX_USER_ROWS = 100;

    private final PageUsageDailyRepository repository;
    private final UserRepository userRepository;
    private final ClockService clock;

    /** Vrai si ce principal doit être mesuré. */
    public static boolean measured(AuthPrincipal principal) {
        return principal != null
                && !principal.impersonated()
                && principal.role() != UserRole.PLATFORM_ADMIN;
    }

    @Transactional
    public void record(AuthPrincipal principal, PageUsageReportRequest request) {
        if (!measured(principal) || request.entries() == null) {
            return;
        }
        LocalDate today = clock.today();
        // Un même écran peut figurer deux fois dans un lot (aller-retour) : on cumule d'abord.
        Map<String, long[]> merged = new LinkedHashMap<>();
        for (PageUsageReportRequest.Entry e : request.entries()) {
            if (e.seconds() <= 0 && e.views() <= 0) {
                continue;
            }
            long[] acc = merged.computeIfAbsent(e.route(), k -> new long[2]);
            acc[0] += e.seconds();
            acc[1] += e.views();
        }
        merged.forEach((route, acc) -> {
            PageUsageDaily row = repository.findByDayAndUserIdAndRoute(today, principal.userId(), route)
                    .orElseGet(() -> {
                        PageUsageDaily created = new PageUsageDaily();
                        created.setDay(today);
                        created.setUserId(principal.userId());
                        created.setRoute(route);
                        return created;
                    });
            row.setRole(principal.role().name());
            row.setSeconds(row.getSeconds() + acc[0]);
            row.setViews((int) Math.min(Integer.MAX_VALUE, row.getViews() + acc[1]));
            repository.save(row);
        });
    }

    public AdminPageUsageResponse overview(int days) {
        int span = clampDays(days);
        LocalDate since = clock.today().minusDays(span - 1L);

        List<AdminPageUsageResponse.DayPoint> daily = repository.totalsByDay(since).stream()
                .map(d -> new AdminPageUsageResponse.DayPoint(d.getDay(), nz(d.getSeconds()), nz(d.getUsers())))
                .toList();

        // Écrans : on replie les lignes (écran, rôle) en une ligne par écran.
        Map<String, long[]> byRoute = new HashMap<>();
        for (var r : repository.totalsByRoute(since)) {
            long[] acc = byRoute.computeIfAbsent(r.getRoute(), k -> new long[5]);
            acc[0] += nz(r.getSeconds());
            acc[1] += nz(r.getViews());
            boolean athlete = UserRole.ATHLETE.name().equals(r.getRole());
            acc[athlete ? 4 : 3] += nz(r.getSeconds());
        }
        // Comptes distincts par écran, tous rôles confondus : recalculés depuis le détail par
        // compte, faute de quoi un compte qui aurait changé de rôle compterait deux fois.
        List<com.coachrun.repository.PageUsageDailyRepository.UserRouteTotals> perUser =
                repository.totalsByUserAndRoute(since);
        Map<String, Long> usersPerRoute = perUser.stream()
                .collect(Collectors.groupingBy(
                        com.coachrun.repository.PageUsageDailyRepository.UserRouteTotals::getRoute,
                        Collectors.counting()));
        List<AdminPageUsageResponse.RouteRow> routes = byRoute.entrySet().stream()
                .map(e -> new AdminPageUsageResponse.RouteRow(e.getKey(), e.getValue()[0], e.getValue()[1],
                        usersPerRoute.getOrDefault(e.getKey(), 0L), e.getValue()[3], e.getValue()[4]))
                .sorted(Comparator.comparingLong(AdminPageUsageResponse.RouteRow::seconds).reversed())
                .toList();

        List<AdminPageUsageResponse.UserRow> users = userRows(perUser);
        long total = routes.stream().mapToLong(AdminPageUsageResponse.RouteRow::seconds).sum();
        long active = perUser.stream().map(r -> r.getUserId()).distinct().count();
        return new AdminPageUsageResponse(span, since, total, active, daily, routes, users);
    }

    /** Les écrans d'un compte, du plus fréquenté au moins fréquenté. */
    public List<AdminPageUsageResponse.UserPageRow> forUser(UUID userId, int days) {
        LocalDate since = clock.today().minusDays(clampDays(days) - 1L);
        return repository.totalsForUser(userId, since).stream()
                .map(r -> new AdminPageUsageResponse.UserPageRow(
                        r.getRoute(), nz(r.getSeconds()), nz(r.getViews()), r.getLastDay()))
                .sorted(Comparator.comparingLong(AdminPageUsageResponse.UserPageRow::seconds).reversed())
                .toList();
    }

    private List<AdminPageUsageResponse.UserRow> userRows(
            List<com.coachrun.repository.PageUsageDailyRepository.UserRouteTotals> perUser) {
        Map<UUID, List<com.coachrun.repository.PageUsageDailyRepository.UserRouteTotals>> grouped =
                perUser.stream().collect(Collectors.groupingBy(
                        com.coachrun.repository.PageUsageDailyRepository.UserRouteTotals::getUserId));
        List<AdminPageUsageResponse.UserRow> rows = new ArrayList<>();
        grouped.forEach((userId, list) -> {
            long seconds = list.stream().mapToLong(r -> nz(r.getSeconds())).sum();
            long views = list.stream().mapToLong(r -> nz(r.getViews())).sum();
            var top = list.stream().max(Comparator.comparingLong(r -> nz(r.getSeconds()))).orElseThrow();
            LocalDate last = list.stream().map(r -> r.getLastDay()).max(LocalDate::compareTo).orElse(null);
            rows.add(new AdminPageUsageResponse.UserRow(userId, null, null, null, seconds, views,
                    list.size(), top.getRoute(), nz(top.getSeconds()), last));
        });
        rows.sort(Comparator.comparingLong(AdminPageUsageResponse.UserRow::seconds).reversed());
        List<AdminPageUsageResponse.UserRow> kept = rows.size() > MAX_USER_ROWS
                ? rows.subList(0, MAX_USER_ROWS) : rows;
        Map<UUID, User> byId = userRepository.findAllById(
                        kept.stream().map(AdminPageUsageResponse.UserRow::userId).toList())
                .stream().collect(Collectors.toMap(User::getId, Function.identity()));
        return kept.stream().map(r -> {
            User u = byId.get(r.userId());
            return new AdminPageUsageResponse.UserRow(r.userId(),
                    u != null ? u.getFullName() : null,
                    u != null ? u.getEmail() : null,
                    u != null ? u.getRole().name() : null,
                    r.seconds(), r.views(), r.pages(), r.topRoute(), r.topRouteSeconds(), r.lastDay());
        }).toList();
    }

    static int clampDays(int days) {
        return Math.max(1, Math.min(MAX_DAYS, days));
    }

    private static long nz(Long v) {
        return v == null ? 0 : v;
    }
}
