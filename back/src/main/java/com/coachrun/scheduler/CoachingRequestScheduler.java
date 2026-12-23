package com.coachrun.scheduler;

import com.coachrun.service.ClockService;
import com.coachrun.service.CoachingRequestService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Les demandes de coaching que personne ne tranche : un rappel à trois jours, un dernier à dix, et
 * la clôture à quatorze, annoncée à l'athlète.
 *
 * <p>Une fois par heure, en journée seulement : une relance reçue à quatre heures du matin
 * n'est lue par personne.</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class CoachingRequestScheduler {

    private final CoachingRequestService requests;
    private final ClockService clock;

    @Scheduled(cron = "${app.coaching.requests-cron:0 22 8-19 * * *}")
    @SchedulerLock(name = "coachingRequestReminders", lockAtLeastFor = "PT1M", lockAtMostFor = "PT20M")
    public void run() {
        int closed = requests.closeOverdue(clock.instant());
        int reminded = requests.remindDue(clock.instant());
        if (closed + reminded > 0) {
            log.info("Demandes de coaching : {} rappel(s), {} close(s) sans réponse.", reminded, closed);
        }
    }
}
