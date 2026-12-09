package com.coachrun.scheduler;

import com.coachrun.service.ErrorAlertService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Toutes les 10 minutes : une erreur s'est-elle emballée dans la dernière heure ? */
@Slf4j
@Component
@RequiredArgsConstructor
public class ErrorAlertScheduler {

    private final ErrorAlertService service;

    @Scheduled(cron = "${app.errors.alert-cron:0 */10 * * * *}", zone = "${app.timezone:Europe/Paris}")
    @SchedulerLock(name = "checkErrorSpikes", lockAtLeastFor = "PT1M", lockAtMostFor = "PT5M")
    public void checkErrorSpikes() {
        int n = service.check();
        if (n > 0) {
            // En WARN et non en ERROR : un ERROR serait lui-même capturé comme erreur.
            log.warn("Pic d'erreurs signalé aux administrateurs ({} erreur(s))", n);
        }
    }
}
