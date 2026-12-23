import { CalculatedBlock, CalculatedBlockEntry, CalculatedSession, CourseRecovery } from '../../../core/models/course.model';
import { WorkoutStepType } from '../../../core/models/workout.model';

/** Forme commune des pas d'une séance planifiée et d'un modèle de bibliothèque. */
export interface ProfileStep {
  stepType?: WorkoutStepType | string | null;
  repetitions?: number | null;
  zone: string | null;
  distanceM?: number | null;
  durationS?: number | null;
}

/**
 * Un morceau du profil de séance : une durée et une intensité de 1 (récupération) à 5 (VO₂).
 *
 * Le profil dessine la forme de la séance, pas ses chiffres : la largeur vaut la durée, la
 * hauteur et la couleur l'intensité. Les chiffres exacts restent dans la liste des blocs.
 */
export interface ProfileSegment {
  durationS: number;
  level: 1 | 2 | 3 | 4 | 5;
}

type Level = ProfileSegment['level'];

/**
 * Vitesse indicative par zone (km/h), seulement pour donner une largeur à un bloc écrit en
 * distance sans durée connue. Les proportions comptent, pas la valeur : un 400 m rapide reste
 * plus court qu'un 400 m de trot.
 */
const NOMINAL_KMH: Record<Level, number> = { 1: 9.5, 2: 11, 3: 12.5, 4: 14, 5: 16 };

function clampLevel(n: number): Level {
  return Math.min(5, Math.max(1, Math.round(n))) as Level;
}

function widthOf(durationS: number | null | undefined, distanceM: number | null | undefined, level: Level): number {
  if (durationS && durationS > 0) return durationS;
  if (distanceM && distanceM > 0) return (distanceM / 1000 / NOMINAL_KMH[level]) * 3600;
  return 0;
}

function push(out: ProfileSegment[], durationS: number, level: Level): void {
  if (durationS <= 0) return;
  const last = out[out.length - 1];
  // Deux morceaux contigus de même intensité ne font qu'une marche (échauffement en deux temps).
  if (last && last.level === level) last.durationS += durationS;
  else out.push({ durationS, level });
}

/** Ancien format « pas » : zone Z1…Z5, répétitions portées par le pas et sa récupération. */
export function profileFromSteps(steps: readonly ProfileStep[] | null | undefined): ProfileSegment[] {
  if (!steps) return [];
  const out: ProfileSegment[] = [];
  const levelOf = (s: ProfileStep): Level => {
    const n = Number((s.zone ?? '').replace(/\D/g, ''));
    if (n >= 1 && n <= 5) return n as Level;
    return s.stepType === 'REPETITION' ? 4 : s.stepType === 'STEADY' ? 2 : 1;
  };
  for (let i = 0; i < steps.length; i++) {
    const s = steps[i];
    const reps = Math.max(1, s.repetitions || 1);
    // « 8× Répétitions » suivi de « 8× Récupération » : on les entrelace, comme sur la piste.
    const next = steps[i + 1];
    if (reps > 1 && next && next.repetitions === reps && next.stepType === 'RECOVERY') {
      const a = levelOf(s), b = levelOf(next);
      for (let r = 0; r < reps; r++) {
        push(out, widthOf(s.durationS, s.distanceM, a), a);
        push(out, widthOf(next.durationS, next.distanceM, b), b);
      }
      i++;
      continue;
    }
    const l = levelOf(s);
    for (let r = 0; r < reps; r++) push(out, widthOf(s.durationS, s.distanceM, l), l);
  }
  return out;
}

const TYPE_LEVEL: Record<string, Level> = {
  warmup: 2, cooldown: 1, easy: 2, recovery: 1, long: 2, run: 2, tempo: 3, threshold: 4, intervals: 5,
};

/** Intensité d'un bloc calculé : l'effort perçu visé s'il est connu, sinon le type du bloc. */
function levelFromCalc(calc: CalculatedBlock | null, rpe: number | null | undefined, type: string): Level {
  const r = rpe ?? (calc?.rpeMin != null && calc?.rpeMax != null ? (calc.rpeMin + calc.rpeMax) / 2 : calc?.rpeMin ?? null);
  // RPE 1–10 → 1–5 : 2 = récup, 4 = endurance, 6 = tempo, 8 = seuil, 9–10 = VO₂.
  if (r != null && r > 0) return clampLevel(r / 2);
  return TYPE_LEVEL[type] ?? 2;
}

function recoveryWidth(rec: CourseRecovery | null | undefined, calc: CalculatedBlock | null): number {
  if (!rec) return 0;
  return calc?.estimatedDurationS ?? widthOf(rec.durationS, rec.distanceM, 1);
}

function pushEntry(out: ProfileSegment[], e: CalculatedBlockEntry): void {
  const b = e.block;
  const reps = Math.max(1, b.reps ?? 1);
  const sets = Math.max(1, b.sets ?? 1);
  for (let s = 0; s < sets; s++) {
    for (let r = 0; r < reps; r++) {
      if (e.steps?.length) {
        for (const st of e.steps) {
          const l = levelFromCalc(st.calc, st.step.rpe, b.type);
          push(out, st.calc?.estimatedDurationS ?? widthOf(st.step.durationS, st.step.distanceM, l), l);
          push(out, recoveryWidth(st.step.recovery, st.recoveryCalc), 1);
        }
      } else {
        const l = levelFromCalc(e.calc, b.rpe, b.type);
        // Le calcul serveur donne la durée du bloc ENTIER (répétitions et séries comprises).
        const once = e.calc?.estimatedDurationS != null ? e.calc.estimatedDurationS / (reps * sets) : null;
        push(out, once ?? widthOf(b.durationS, b.distanceM, l), l);
      }
      // Récupération entre deux répétitions, pas après la dernière.
      if (r < reps - 1) push(out, recoveryWidth(b.recovery, e.recoveryCalc), 1);
    }
    if (s < sets - 1) push(out, widthOf(b.setRecovery?.durationS, b.setRecovery?.distanceM, 1), 1);
  }
}

/** Séance structurée (blocs) avec ses cibles calculées pour l'athlète. */
export function profileFromCalculated(c: CalculatedSession | null | undefined): ProfileSegment[] {
  if (!c) return [];
  const out: ProfileSegment[] = [];
  for (const e of [...(c.warmup ?? []), ...(c.main ?? []), ...(c.cooldown ?? [])]) pushEntry(out, e);
  return out;
}

/** « 52 min », « 1 h 05 ». */
export function profileDurationLabel(totalS: number): string {
  const m = Math.round(totalS / 60);
  if (m < 60) return `${m} min`;
  return `${Math.floor(m / 60)} h ${String(m % 60).padStart(2, '0')}`;
}

/**
 * Couleur du thème pour une clé de zone (« Z3 », « 3 », « Zone 3 ») ; gris neutre pour une clé
 * qui ne dit pas son rang. Sert de repli quand le modèle de zones du coach n'a pas de couleur.
 */
export function themeZoneColor(zone: string | null | undefined): string {
  const n = Number(/(\d)/.exec(zone ?? '')?.[1]);
  return n >= 1 && n <= 5 ? `var(--zone-${n})` : 'var(--ink-4)';
}
