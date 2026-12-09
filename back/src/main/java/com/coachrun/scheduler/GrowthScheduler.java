package com.coachrun.scheduler;

import com.coachrun.service.AdminGrowthService;
import com.coachrun.service.AutoNudgeService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Croissance : photo des indicateurs le lundi à 6 h (avant le résumé de 8 h), et relances
 * automatiques des coachs chaque jour à 10 h (une heure où un e-mail se lit), si elles sont actives.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class GrowthScheduler {

    private final AdminGrowthService growth;
    private final AutoNudgeService nudges;

    @Scheduled(cron = "${app.growth.snapshot-cron:0 0 6 * * MON}", zone = "${app.timezone:Europe/Paris}")
    @SchedulerLock(name = "snapshotKpis", lockAtLeastFor = "PT5M", lockAtMostFor = "PT30M")
    public void snapshotKpis() {
        log.info("Photo hebdomadaire des indicateurs : {} valeur(s) ajoutée(s)", growth.snapshot());
    }

    @Scheduled(cron = "${app.growth.nudge-cron:0 0 10 * * *}", zone = "${app.timezone:Europe/Paris}")
    @SchedulerLock(name = "sendAutoNudges", lockAtLeastFor = "PT5M", lockAtMostFor = "PT30M")
    public void sendAutoNudges() {
        int sent = nudges.run();
        if (sent > 0) {
            log.info("Relances automatiques envoyées : {}", sent);
        }
    }
}
