package com.coachrun.service;

import com.coachrun.dto.response.AdminInsightsResponse;
import com.coachrun.dto.response.AdminTechResponse;
import com.coachrun.entity.User;
import com.coachrun.entity.enums.ErrorEventStatus;
import com.coachrun.entity.enums.UserRole;
import com.coachrun.entity.enums.UserStatus;
import com.coachrun.exception.NotFoundException;
import com.coachrun.repository.ErrorEventRepository;
import com.coachrun.repository.UserActivityDayRepository;
import com.coachrun.repository.UserRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

/**
 * Résumé hebdomadaire du hub de pilotage : ce qu'il faut regarder lundi matin sans ouvrir le
 * back-office.
 *
 * <p>Les chiffres viennent des mêmes calculs que les écrans (indicateurs, santé technique,
 * erreurs) : un e-mail qui dirait autre chose que l'écran qu'il propose d'ouvrir ne servirait
 * qu'à semer le doute.</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AdminDigestService {

    private final AdminInsightsService insights;
    private final AdminTechService tech;
    private final ErrorEventRepository errorEvents;
    private final UserActivityDayRepository activityDays;
    private final UserRepository users;
    private final NotificationService notifications;
    private final ClockService clock;

    @PersistenceContext
    private EntityManager em;

    /**
     * @param activeUsers         comptes venus sur l'app ces 7 derniers jours
     * @param activeUsersPrevious la semaine d'avant, pour la tendance ({@code null} tant que les
     *                            jours d'activité ne couvrent pas cette semaine-là)
     * @param feedbackRate        part des séances faites avec un retour, sur 7 jours ({@code null}
     *                            sans séance faite)
     */
    public record Digest(LocalDate from, LocalDate to, long newCoaches, long newAthletes,
                         long activeUsers, Long activeUsersPrevious, long openErrors, long errorsThisWeek,
                         long coachesAtRisk, long athletesWithoutPlan, long syncIssues,
                         Double feedbackRate, long doneSessions) {
    }

    @Transactional(readOnly = true)
    public Digest build() {
        LocalDate today = clock.today();
        LocalDate from = today.minusDays(7);
        Instant weekAgo = clock.instant().minus(7, ChronoUnit.DAYS);

        long newCoaches = countSignups(List.of(UserRole.HEAD_COACH, UserRole.COACH), weekAgo);
        long newAthletes = countSignups(List.of(UserRole.ATHLETE), weekAgo);
        long active = users.countByLastSeenAtAfter(weekAgo);
        long previous = activityDays.countActiveUsersBetween(from.minusDays(7), from);

        List<AdminInsightsResponse.CoachUnplanned> unplanned = insights.unplannedAthletes();
        long withoutPlan = unplanned.stream().mapToLong(c -> c.athletes().size()).sum();
        AdminTechResponse.SyncHealth sync = tech.syncHealth();
        AdminInsightsResponse.FeedbackRate feedback = insights.feedbackRate(7);

        return new Digest(from, today, newCoaches, newAthletes, active,
                // Une semaine précédente vide veut dire « pas encore mesurée » (table récente),
                // pas « personne » : on ne montre pas une hausse de 100 % qui n'existe pas.
                previous > 0 ? previous : null,
                errorEvents.countByStatus(ErrorEventStatus.OPEN),
                errorEvents.countByStatusAndLastSeenAtAfter(ErrorEventStatus.OPEN, weekAgo),
                insights.coachesAtRisk().size(), withoutPlan, sync.issues().size(),
                feedback.done() > 0 ? (double) feedback.withFeedback() / feedback.done() : null,
                feedback.done());
    }

    /** Envoi du lundi : à chaque administrateur actif qui reçoit ses e-mails. */
    @Transactional(readOnly = true)
    public int sendWeekly() {
        List<User> admins = users.findByRoleAndStatus(UserRole.PLATFORM_ADMIN, UserStatus.ACTIVE);
        if (admins.isEmpty()) {
            return 0;
        }
        Digest digest = build();
        int sent = 0;
        for (User admin : admins) {
            if (admin.getEmail() != null && admin.isNotifyEmailEnabled()) {
                notifications.notifyPilotageDigest(admin, digest);
                sent++;
            }
        }
        return sent;
    }

    /** « Envoyer maintenant » depuis le back-office, pour voir le rendu sans attendre lundi. */
    @Transactional(readOnly = true)
    public void sendTo(UUID adminId) {
        User admin = users.findById(adminId).orElseThrow(() -> new NotFoundException("Compte introuvable"));
        notifications.notifyPilotageDigest(admin, build());
    }

    private long countSignups(List<UserRole> roles, Instant since) {
        return em.createQuery("select count(u) from User u where u.role in :roles and u.createdAt >= :since",
                        Long.class)
                .setParameter("roles", roles)
                .setParameter("since", since)
                .getSingleResult();
    }
}
