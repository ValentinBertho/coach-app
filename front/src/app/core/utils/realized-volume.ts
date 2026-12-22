import { Activity } from '../models/activity.model';
import { Workout } from '../models/workout.model';
import { usableDurationS } from './planned-volume';

type RealizedActivity = Pick<Activity, 'activityDate' | 'matchedWorkoutId'>;

/**
 * Séances validées qu'aucune sortie ne documente : l'athlète a couru sans montre.
 *
 * <p>Le réalisé n'additionnait que les sorties importées, et une semaine entièrement validée
 * affichait « 0 km · 0 séance ». Même règle que {@code RealizedVolume} côté serveur : une sortie
 * non rapprochée le même jour écarte la séance, sinon ses kilomètres compteraient deux fois.</p>
 */
export function validatedWithoutActivity(
  workouts: Workout[],
  activities: RealizedActivity[],
): Workout[] {
  const matched = new Set(activities.map((a) => a.matchedWorkoutId).filter((id) => !!id));
  const unmatchedDays = new Set(
    activities.filter((a) => !a.matchedWorkoutId).map((a) => a.activityDate),
  );
  return workouts.filter(
    (w) =>
      w.type !== 'REST' &&
      (w.status === 'COMPLETED' || w.status === 'PARTIAL') &&
      !matched.has(w.id) &&
      !unmatchedDays.has(w.scheduledDate),
  );
}

/** Durée réalisée d'une telle séance : la durée déclarée si elle a été écourtée, sinon la prévue. */
export function validatedDurationS(w: Workout): number {
  return (w.status === 'PARTIAL' ? w.actualDurationS : w.targetDurationS) ?? 0;
}

/**
 * Distance réalisée d'une telle séance, depuis sa distance prévue (m). Une séance écourtée compte au
 * prorata du temps déclaré, et pour rien quand ce temps est inconnu.
 */
export function validatedDistanceM(w: Workout, plannedDistanceM: number): number {
  if (w.status !== 'PARTIAL') return plannedDistanceM;
  const target = usableDurationS(w.targetDurationS);
  if (target == null || w.actualDurationS == null) return 0;
  return Math.round(plannedDistanceM * Math.min(1, w.actualDurationS / target));
}
