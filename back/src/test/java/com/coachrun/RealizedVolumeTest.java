package com.coachrun;

import com.coachrun.entity.Activity;
import com.coachrun.entity.Workout;
import com.coachrun.entity.enums.WorkoutStatus;
import com.coachrun.entity.enums.WorkoutType;
import com.coachrun.util.RealizedVolume;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Les kilomètres d'un athlète qui court sans montre et valide ses séances. */
class RealizedVolumeTest {

    private static final LocalDate DAY = LocalDate.of(2026, 12, 15);

    @Test
    void aValidatedSessionWithoutActivityCounts() {
        Workout w = workout(WorkoutStatus.COMPLETED);

        assertThat(RealizedVolume.validatedWithoutActivity(List.of(w), List.of())).containsExactly(w);
        assertThat(RealizedVolume.distanceM(w, 12_000)).isEqualTo(12_000);
    }

    @Test
    void aSessionAlreadyCoveredByAnActivityIsNotCountedTwice() {
        Workout w = workout(WorkoutStatus.COMPLETED);

        assertThat(RealizedVolume.validatedWithoutActivity(List.of(w), List.of(activity(w.getId())))).isEmpty();
        assertThat(RealizedVolume.validatedWithoutActivity(List.of(w), List.of(activity(null)))).isEmpty();
    }

    @Test
    void sessionsNotDoneAndRestDaysAreIgnored() {
        Workout rest = workout(WorkoutStatus.COMPLETED);
        rest.setType(WorkoutType.REST);

        assertThat(RealizedVolume.validatedWithoutActivity(
                List.of(workout(WorkoutStatus.PLANNED), workout(WorkoutStatus.MISSED), rest), List.of())).isEmpty();
    }

    @Test
    void aShortenedSessionCountsForTheTimeActuallyRun() {
        Workout w = workout(WorkoutStatus.PARTIAL);
        assertThat(RealizedVolume.distanceM(w, 12_000)).isNull();

        w.setActualDurationS(1800);
        assertThat(RealizedVolume.distanceM(w, 12_000)).isEqualTo(6000);
    }

    private static Workout workout(WorkoutStatus status) {
        Workout w = new Workout();
        w.setId(UUID.randomUUID());
        w.setType(WorkoutType.ENDURANCE);
        w.setStatus(status);
        w.setScheduledDate(DAY);
        w.setTargetDurationS(3600);
        return w;
    }

    private static Activity activity(UUID matchedWorkoutId) {
        Activity a = new Activity();
        a.setActivityDate(DAY);
        a.setMatchedWorkoutId(matchedWorkoutId);
        return a;
    }
}
