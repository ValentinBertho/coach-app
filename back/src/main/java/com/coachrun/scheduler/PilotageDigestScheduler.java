package com.coachrun.scheduler;

import com.coachrun.service.AdminDigestService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Résumé de pilotage, le lundi à 8 h (heure de Paris), aux administrateurs.
 *
 * <p>Une fois par semaine et non par jour : les indicateurs (rétention, adoption, coachs à
 * relancer) bougent à l'échelle de la semaine, et un e-mail quotidien qui répète les mêmes
 * chiffres cesse d'être lu. Les erreurs urgentes, elles, ont déjà Sentry.</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PilotageDigestScheduler {

    private final AdminDigestService digestService;

    @Scheduled(cron = "${app.pilotage.digest-cron:0 0 8 * * MON}", zone = "${app.timezone:Europe/Paris}")
    @SchedulerLock(name = "sendPilotageDigest", lockAtLeastFor = "PT5M", lockAtMostFor = "PT15M")
    public void sendPilotageDigest() {
        int sent = digestService.sendWeekly();
        log.info("Résumé de pilotage envoyé à {} administrateur(s)", sent);
    }
}
