package com.coachrun.service;

import com.coachrun.entity.ErrorEvent;
import com.coachrun.entity.User;
import com.coachrun.entity.enums.ErrorEventStatus;
import com.coachrun.entity.enums.UserRole;
import com.coachrun.entity.enums.UserStatus;
import com.coachrun.repository.ErrorEventRepository;
import com.coachrun.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Alerte sur un pic d'erreurs : un e-mail aux administrateurs quand une même erreur se produit
 * au moins {@code threshold} fois en une heure.
 *
 * <p>Fenêtre d'une heure par erreur : au début de la fenêtre, on note son compteur
 * d'occurrences ; à chaque passage (toutes les 10 minutes), l'écart avec ce compteur dit combien
 * de fois elle est revenue depuis. Une fenêtre de plus d'une heure repart du compteur du moment.
 * C'est plus simple qu'une table d'occurrences horodatées, et suffisant pour « ça s'emballe ».</p>
 *
 * <p>Une erreur ignorée n'alerte jamais ; une alerte par erreur au plus toutes les 6 heures,
 * pour qu'une panne longue ne devienne pas une avalanche d'e-mails.</p>
 */
@Service
@RequiredArgsConstructor
public class ErrorAlertService {

    static final Duration WINDOW = Duration.ofHours(1);
    static final Duration COOLDOWN = Duration.ofHours(6);

    private final ErrorEventRepository errorEvents;
    private final UserRepository users;
    private final NotificationService notifications;
    private final ClockService clock;

    @Value("${app.errors.alert-threshold:20}")
    private int threshold = 20;

    /** @return le nombre d'erreurs signalées par ce passage */
    @Transactional
    public int check() {
        Instant now = clock.instant();
        List<NotificationService.ErrorSpike> spikes = new ArrayList<>();
        for (ErrorEvent e : errorEvents.findByStatusNotAndLastSeenAtAfter(ErrorEventStatus.IGNORED, now.minus(WINDOW))) {
            long base = e.getAlertBaseline() != null ? e.getAlertBaseline() : 0;
            Instant since = e.getAlertBaselineAt() != null ? e.getAlertBaselineAt() : e.getFirstSeenAt();
            if (since == null || since.isBefore(now.minus(WINDOW))) {
                // Fenêtre échue : on repart d'ici. Une erreur ancienne réapparue n'a donc pas
                // d'alerte sur tout son historique, seulement sur ce qui arrive maintenant.
                e.setAlertBaseline(e.getOccurrences());
                e.setAlertBaselineAt(now);
                continue;
            }
            long delta = e.getOccurrences() - base;
            boolean cooling = e.getAlertedAt() != null && e.getAlertedAt().isAfter(now.minus(COOLDOWN));
            if (delta >= threshold && !cooling) {
                spikes.add(new NotificationService.ErrorSpike(e.getId(), e.getTitle(), delta, e.getLastPath()));
                e.setAlertedAt(now);
                e.setAlertBaseline(e.getOccurrences());
                e.setAlertBaselineAt(now);
            }
        }
        if (spikes.isEmpty()) {
            return 0;
        }
        spikes.sort(Comparator.comparingLong(NotificationService.ErrorSpike::count).reversed());
        for (User admin : users.findByRoleAndStatus(UserRole.PLATFORM_ADMIN, UserStatus.ACTIVE)) {
            notifications.notifyErrorSpike(admin, spikes, threshold);
        }
        return spikes.size();
    }

    public int threshold() {
        return threshold;
    }
}
