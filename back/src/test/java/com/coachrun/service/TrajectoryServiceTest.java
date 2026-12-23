package com.coachrun.service;

import com.coachrun.engine.TrajectoryEngine;
import com.coachrun.engine.VdotEngine;
import com.coachrun.entity.Athlete;
import com.coachrun.entity.AthletePerformance;
import com.coachrun.entity.RaceObjective;
import com.coachrun.entity.enums.RaceObjectiveStatus;
import com.coachrun.entity.enums.RacePriority;
import com.coachrun.entity.enums.RunDistance;
import com.coachrun.repository.AthletePerformanceRepository;
import com.coachrun.repository.AthleteRepository;
import com.coachrun.repository.RaceObjectiveRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * La date d'un chrono de référence est facultative (la création d'un athlète n'en demande pas) :
 * la projection doit s'afficher quand même, et la progression ne se lire que sur les chronos datés.
 */
class TrajectoryServiceTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 6, 1);

    private final RaceObjectiveRepository races = mock(RaceObjectiveRepository.class);
    private final AthletePerformanceRepository performances = mock(AthletePerformanceRepository.class);
    private final AthleteRepository athletes = mock(AthleteRepository.class);
    private final ClockService clock = mock(ClockService.class);
    private final VdotEngine vdotEngine = new VdotEngine();
    private final UUID athleteId = UUID.randomUUID();

    private final TrajectoryService service = new TrajectoryService(races, performances, athletes,
            mock(AthleteLoadService.class), mock(AthletePhysioService.class),
            new TrajectoryEngine(vdotEngine), vdotEngine, clock);

    @BeforeEach
    void setUp() {
        Athlete athlete = new Athlete();
        athlete.setVdot(BigDecimal.valueOf(45));
        RaceObjective race = new RaceObjective();
        race.setName("10 km de Vannes");
        race.setRaceDate(TODAY.plusWeeks(10));
        race.setDistanceM(10_000);
        race.setPriority(RacePriority.A);
        race.setStatus(RaceObjectiveStatus.UPCOMING);
        when(clock.today()).thenReturn(TODAY);
        when(athletes.findById(athleteId)).thenReturn(Optional.of(athlete));
        when(races.findByAthleteIdOrderByRaceDateAsc(athleteId)).thenReturn(List.of(race));
    }

    @Test
    void anUndatedPerformanceDoesNotBreakTheProjection() {
        history(performance(2700, null), performance(2760, TODAY.minusWeeks(8)));

        var trajectory = service.forAthlete(athleteId);

        assertThat(trajectory.projectedTimeS()).isPositive();
        assertThat(trajectory.vdotPerWeek()).isNull();
    }

    @Test
    void onlyUndatedPerformancesGiveAProjectionWithoutProgress() {
        history(performance(2700, null), performance(2760, null));

        var trajectory = service.forAthlete(athleteId);

        assertThat(trajectory.projectedTimeS()).isPositive();
        assertThat(trajectory.vdotPerWeek()).isNull();
    }

    @Test
    void theProgressIsReadOnDatedPerformancesOnly() {
        AthletePerformance recent = performance(2600, TODAY.minusWeeks(1));
        AthletePerformance old = performance(2900, TODAY.minusWeeks(11));
        history(recent, old);
        Double expected = service.forAthlete(athleteId).vdotPerWeek();

        history(performance(2400, null), recent, old);

        assertThat(expected).isPositive();
        assertThat(service.forAthlete(athleteId).vdotPerWeek()).isEqualTo(expected);
    }

    private void history(AthletePerformance... list) {
        when(performances.findByAthleteIdOrderByDateSetDescCreatedAtDesc(athleteId)).thenReturn(List.of(list));
    }

    private AthletePerformance performance(int seconds, LocalDate date) {
        AthletePerformance p = new AthletePerformance();
        p.setDistance(RunDistance.D10KM);
        p.setTimeSeconds(seconds);
        p.setDateSet(date);
        return p;
    }
}
