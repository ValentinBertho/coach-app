package com.coachrun.service;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** L'écart de charge se dit en pourcentage, jamais en sigle. */
class LoadGapTest {

    @Test
    void theRatioReadsAsAGapToTheUsualLoad() {
        assertThat(CoachDashboardService.loadGap(1.6))
                .isEqualTo("Charge 60 % au-dessus de son habituel, sur 7 jours.");
        assertThat(CoachDashboardService.loadGap(0.7))
                .isEqualTo("Charge 30 % en dessous de son habituel, sur 7 jours.");
    }
}
