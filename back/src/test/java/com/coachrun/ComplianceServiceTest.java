package com.coachrun;

import com.coachrun.dto.response.ActivityLapsResponse;
import com.coachrun.dto.response.ActivityLapsResponse.Kind;
import com.coachrun.dto.response.ActivityLapsResponse.Lap;
import com.coachrun.engine.ComplianceEngine;
import com.coachrun.entity.Activity;
import com.coachrun.entity.Athlete;
import com.coachrun.entity.Club;
import com.coachrun.entity.Workout;
import com.coachrun.repository.ActivityRepository;
import com.coachrun.repository.WorkoutRepository;
import com.coachrun.service.ActivityService;
import com.coachrun.service.ComplianceService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Pas de verdict sans tours exploitables : un fichier sans tours ne fait pas une séance ratée. */
class ComplianceServiceTest {

    private static final String CALCULATED = """
            {"warmup":[],"cooldown":[],
             "main":[{"block":{"id":"m1","type":"intervals","reps":2,"distanceM":1000},
                      "calc":{"computable":true,"paceMinSecPerKm":200,"paceMaxSecPerKm":210}}]}""";

    private final ActivityService activityService = mock(ActivityService.class);
    private final ActivityRepository activityRepository = mock(ActivityRepository.class);
    private final ComplianceService service = new ComplianceService(mock(WorkoutRepository.class),
            activityRepository, activityService, new ComplianceEngine(), new ObjectMapper());

    @Test
    void kilometreSplitsGiveNoVerdict() {
        assertThat(scoreFor(Kind.SPLIT, lap(1, 1000, 330), lap(2, 1000, 325), lap(3, 1000, 205))).isNull();
    }

    @Test
    void automaticKilometreLapsGiveNoVerdict() {
        assertThat(scoreFor(Kind.DEVICE, lap(1, 1000, 330), lap(2, 1000, 325), lap(3, 400, 130))).isNull();
    }

    @Test
    void lapsOfTheSessionAreJudged() {
        assertThat(scoreFor(Kind.DEVICE, lap(1, 3500, 1155), lap(2, 1000, 205), lap(3, 250, 90),
                lap(4, 1000, 204))).isEqualTo(100);
    }

    private Integer scoreFor(Kind kind, Lap... laps) {
        Club club = new Club();
        club.setId(UUID.randomUUID());
        Athlete athlete = new Athlete();
        athlete.setId(UUID.randomUUID());
        Workout workout = new Workout();
        workout.setId(UUID.randomUUID());
        workout.setClub(club);
        workout.setAthlete(athlete);
        workout.setCalculatedPaces(CALCULATED);
        Activity activity = new Activity();
        activity.setId(UUID.randomUUID());
        activity.setAthlete(athlete);

        when(activityRepository.findByAthleteIdAndMatchedWorkoutId(athlete.getId(), workout.getId()))
                .thenReturn(Optional.of(activity));
        when(activityService.laps(any(), any(), any(), any()))
                .thenReturn(new ActivityLapsResponse(kind, List.of(laps)));
        return service.compute(workout).scorePct();
    }

    private static Lap lap(int index, int distanceM, int durationS) {
        return Lap.of(index, distanceM, durationS, null, null, null, null);
    }
}
