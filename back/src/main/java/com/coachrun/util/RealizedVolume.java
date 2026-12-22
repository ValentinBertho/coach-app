package com.coachrun.util;

import com.coachrun.entity.Activity;
import com.coachrun.entity.Workout;
import com.coachrun.entity.enums.WorkoutStatus;
import com.coachrun.entity.enums.WorkoutType;

import java.time.LocalDate;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Volume réalisé d'une séance que l'athlète a validée <b>sans montre</b>.
 *
 * <p>Le réalisé n'additionnait que les sorties importées : un athlète qui court sans montre et
 * valide toutes ses séances affichait « 0 km » en regard d'un prévu complet. Quand il déclare la
 * séance faite, c'est la prescription qui dit ce qu'il a couru — la règle qu'applique déjà la
 * charge réalisée.</p>
 */
public final class RealizedVolume {

    private RealizedVolume() {
    }

    /**
     * Séances validées qu'aucune sortie ne documente.
     *
     * <p>Une sortie non rapprochée le même jour suffit à écarter la séance : c'est très probablement
     * elle, et compter les deux doublerait les kilomètres.</p>
     */
    public static List<Workout> validatedWithoutActivity(Collection<Workout> workouts,
                                                         Collection<Activity> activities) {
        Set<UUID> matched = new HashSet<>();
        Set<LocalDate> unmatchedDays = new HashSet<>();
        for (Activity a : activities) {
            if (a.getMatchedWorkoutId() != null) {
                matched.add(a.getMatchedWorkoutId());
            } else {
                unmatchedDays.add(a.getActivityDate());
            }
        }
        return workouts.stream()
                .filter(w -> w.getType() != WorkoutType.REST)
                .filter(w -> w.getStatus() == WorkoutStatus.COMPLETED
                        || w.getStatus() == WorkoutStatus.PARTIAL)
                .filter(w -> !matched.contains(w.getId()))
                .filter(w -> !unmatchedDays.contains(w.getScheduledDate()))
                .toList();
    }

    /**
     * Distance à compter pour une telle séance : celle prévue, au prorata du temps déclaré si elle a
     * été écourtée. Écourtée sans durée déclarée, elle reste inconnue ({@code null}).
     *
     * @param plannedDistanceM distance prévue retenue (cf. {@link PlannedVolume#distanceOrEstimate})
     */
    public static Integer distanceM(Workout w, Integer plannedDistanceM) {
        if (plannedDistanceM == null || w.getStatus() != WorkoutStatus.PARTIAL) {
            return plannedDistanceM;
        }
        Integer target = PlannedVolume.usableDurationS(w.getTargetDurationS());
        if (target == null || w.getActualDurationS() == null) {
            return null;
        }
        double share = Math.min(1.0, w.getActualDurationS() / (double) target);
        return (int) Math.round(plannedDistanceM * share);
    }
}
