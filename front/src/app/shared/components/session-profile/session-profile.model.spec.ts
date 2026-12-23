import { profileDurationLabel, profileFromCalculated, profileFromSteps, themeZoneColor } from './session-profile.model';
import { CalculatedSession } from '../../../core/models/course.model';
import { WorkoutStep } from '../../../core/models/workout.model';

const step = (p: Partial<WorkoutStep>): WorkoutStep =>
  ({ stepType: 'STEADY', repetitions: 1, zone: null, distanceM: null, durationS: null, notes: null, ...p });

describe('session profile', () => {
  it('interleaves repetitions with their recovery, like on the track', () => {
    const segs = profileFromSteps([
      step({ stepType: 'WARMUP', zone: 'Z2', durationS: 900 }),
      step({ stepType: 'REPETITION', repetitions: 3, zone: 'Z5', distanceM: 400 }),
      step({ stepType: 'RECOVERY', repetitions: 3, zone: 'Z1', distanceM: 200 }),
      step({ stepType: 'COOLDOWN', zone: 'Z1', durationS: 600 }),
    ]);
    expect(segs.map((s) => s.level)).toEqual([2, 5, 1, 5, 1, 5, 1]);
    // la dernière récup et le retour au calme, de même intensité, ne font qu'une marche
    expect(segs[6].durationS).toBeGreaterThan(600);
    expect(segs[0].durationS).toBe(900);
  });

  it('splits a calculated block into reps, with recovery only between them', () => {
    const block = { id: 'b', type: 'intervals', reps: 4, distanceM: 1000, recovery: { type: 'jog', durationS: 90 } };
    const calc = { estimatedDurationS: 800, rpeMin: 8, rpeMax: 9 } as never;
    const session = {
      warmup: [], cooldown: [], totalDistanceM: null, totalDurationS: null,
      main: [{ block, calc, recoveryCalc: null }],
    } as unknown as CalculatedSession;
    const segs = profileFromCalculated(session);
    expect(segs.length).toBe(7);
    expect(segs[0]).toEqual({ durationS: 200, level: 4 });
    expect(segs[1]).toEqual({ durationS: 90, level: 1 });
  });

  it('falls back on the block type when no effort is given', () => {
    const session = {
      warmup: [], cooldown: [], totalDistanceM: null, totalDurationS: null,
      main: [{ block: { id: 'b', type: 'threshold', durationS: 1200 }, calc: null, recoveryCalc: null }],
    } as unknown as CalculatedSession;
    expect(profileFromCalculated(session)).toEqual([{ durationS: 1200, level: 4 }]);
  });

  it('writes durations the French way', () => {
    expect(profileDurationLabel(52 * 60)).toBe('52 min');
    expect(profileDurationLabel(65 * 60)).toBe('1 h 05');
  });
});

describe('themeZoneColor', () => {
  it('maps a zone key to its theme colour, and anything else to neutral grey', () => {
    expect(themeZoneColor('Z3')).toBe('var(--zone-3)');
    expect(themeZoneColor('Zone 5')).toBe('var(--zone-5)');
    expect(themeZoneColor('Seuil')).toBe('var(--ink-4)');
    expect(themeZoneColor('Z9')).toBe('var(--ink-4)');
  });
});
