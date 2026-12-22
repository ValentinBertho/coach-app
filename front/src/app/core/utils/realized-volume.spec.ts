import { Workout } from '../models/workout.model';
import {
  validatedDistanceM,
  validatedDurationS,
  validatedWithoutActivity,
} from './realized-volume';

describe('realized-volume', () => {
  const workout = (over: Partial<Workout>): Workout =>
    ({
      id: 'w1',
      type: 'ENDURANCE',
      status: 'COMPLETED',
      scheduledDate: '2026-12-15',
      targetDurationS: 3600,
      actualDurationS: null,
      ...over,
    }) as Workout;

  it('compte une séance validée sans montre', () => {
    const w = workout({});
    expect(validatedWithoutActivity([w], [])).toEqual([w]);
    expect(validatedDistanceM(w, 12_000)).toBe(12_000);
    expect(validatedDurationS(w)).toBe(3600);
  });

  it('ne compte pas une séance déjà documentée par une sortie', () => {
    const matched = { activityDate: '2026-12-15', matchedWorkoutId: 'w1' };
    expect(validatedWithoutActivity([workout({})], [matched])).toEqual([]);
  });

  it('ne double pas une sortie du même jour restée sans séance', () => {
    const unmatched = { activityDate: '2026-12-15', matchedWorkoutId: null };
    expect(validatedWithoutActivity([workout({})], [unmatched])).toEqual([]);
  });

  it('ignore les séances à faire, manquées et le repos', () => {
    const list = [
      workout({ status: 'PLANNED' }),
      workout({ status: 'MISSED' }),
      workout({ type: 'REST' }),
    ];
    expect(validatedWithoutActivity(list, [])).toEqual([]);
  });

  it('compte une séance écourtée au prorata du temps déclaré', () => {
    const w = workout({ status: 'PARTIAL', actualDurationS: 1800 });
    expect(validatedDistanceM(w, 12_000)).toBe(6000);
    expect(validatedDurationS(w)).toBe(1800);
    expect(validatedDistanceM(workout({ status: 'PARTIAL' }), 12_000)).toBe(0);
  });
});
