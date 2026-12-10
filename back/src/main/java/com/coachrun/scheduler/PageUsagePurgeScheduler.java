package com.coachrun.scheduler;

import com.coachrun.entity.enums.ErrorEventStatus;
import com.coachrun.repository.ApiTimingDailyRepository;
import com.coachrun.repository.ErrorEventRepository;
import com.coachrun.repository.PageUsageDailyRepository;
import com.coachrun.repository.UserActivityDayRepository;
import com.coachrun.service.ClockService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

/**
 * Purge des mesures du hub de pilotage : temps passé par écran (90 jours), erreurs closes qui
 * ne se sont plus reproduites depuis 90 jours, jours d'activité (13 mois, de quoi lire une
 * rétention sur un an) et temps de réponse de l'API (90 jours).
 *
 * <p>Le temps par écran est une donnée personnelle : il se garde le temps d'éclairer une décision
 * de produit (un trimestre), pas davantage. Les erreurs encore ouvertes ne sont jamais purgées —
 * les effacer reviendrait à les « traiter » par l'oubli.</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PageUsagePurgeScheduler {

    private final PageUsageDailyRepository pageUsageRepository;
    private final ErrorEventRepository errorEventRepository;
    private final UserActivityDayRepository activityDayRepository;
    private final ApiTimingDailyRepository apiTimingRepository;
    private final ClockService clock;
    private final com.coachrun.service.AdminRelationService relations;
    private final com.coachrun.service.AdminInboxService inbox;

    @Value("${app.usage.activity-retention-months:13}")
    private int activityRetentionMonths;

    @Value("${app.usage.timing-retention-days:90}")
    private int timingRetentionDays;

    @Value("${app.usage.retention-days:90}")
    private int usageRetentionDays;

    @Value("${app.errors.closed-retention-days:90}")
    private int errorRetentionDays;

    @Scheduled(cron = "${app.usage.purge-cron:0 45 3 * * *}")
    @SchedulerLock(name = "purgePilotage", lockAtLeastFor = "PT1M", lockAtMostFor = "PT15M")
    @Transactional
    public void purge() {
        if (usageRetentionDays > 0) {
            int removed = pageUsageRepository.deleteByDayBefore(clock.today().minusDays(usageRetentionDays));
            if (removed > 0) {
                log.info("Temps par écran purgé : {} ligne(s)", removed);
            }
        }
        if (errorRetentionDays > 0) {
            Instant cutoff = clock.instant().minus(errorRetentionDays, ChronoUnit.DAYS);
            int removed = errorEventRepository.deleteClosedBefore(ErrorEventStatus.OPEN, cutoff);
            if (removed > 0) {
                log.info("Erreurs closes purgées : {}", removed);
            }
        }
        if (activityRetentionMonths > 0) {
            int removed = activityDayRepository.deleteByActivityDayBefore(
                    clock.today().minusMonths(activityRetentionMonths));
            if (removed > 0) {
                log.info("Jours d'activité purgés : {} ligne(s)", removed);
            }
        }
        if (timingRetentionDays > 0) {
            apiTimingRepository.deleteByTimingDayBefore(clock.today().minusDays(timingRetentionDays));
        }
        // Notes, étiquettes et rappels n'ont pas de clé étrangère (ils visent un compte OU un
        // club) : ce qui vise un compte ou un club supprimé part ici.
        relations.purgeOrphans();
        int conversations = inbox.purgeExpired();
        if (conversations > 0) {
            log.info("Messagerie : {} fil(s) inactif(s) purgé(s)", conversations);
        }
    }
}
