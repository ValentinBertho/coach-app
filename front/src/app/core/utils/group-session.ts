import { ScheduledStrength } from '../models/strength.model';
import { Workout } from '../models/workout.model';
import { GroupCalendarRow } from '../services/training-group.service';

/** La copie d'une séance de groupe chez un de ses athlètes. */
export interface GroupMember {
  readonly athleteId: string;
  readonly name: string;
  readonly kind: 'course' | 'strength';
  readonly session: Workout | ScheduledStrength;
  readonly canWrite: boolean;
  /** Déjà courue (ou déclarée manquée) : on ne la réécrit plus. */
  readonly done: boolean;
}

/**
 * Une séance commune à plusieurs athlètes du groupe, le même jour.
 *
 * <p>Le serveur range une copie indépendante par athlète — chacun a ses allures — et rien ne les
 * relie. On reconnaît donc la séance comme un coach la reconnaît à l'œil : même jour, et même nom
 * ou même modèle d'origine. Les séances déjà posées avant cette vue en profitent aussi.</p>
 */
export interface GroupSession {
  readonly key: string;
  readonly kind: 'course' | 'strength';
  readonly date: string;
  readonly title: string;
  readonly members: GroupMember[];
  /** Taille du groupe : « 3 sur 4 » dit d'un coup d'œil qu'il manque quelqu'un. */
  readonly total: number;
}

function memberOf(
  row: GroupCalendarRow,
  session: Workout | ScheduledStrength,
  kind: 'course' | 'strength',
): GroupMember {
  return {
    athleteId: row.athleteId,
    name: row.firstName,
    kind,
    session,
    canWrite: row.canWrite,
    done: isDone(kind, session),
  };
}

function isDone(
  kind: 'course' | 'strength',
  session: Workout | ScheduledStrength,
): boolean {
  return kind === 'course'
    ? (session as Workout).status !== 'PLANNED'
    : (session as ScheduledStrength).completed;
}

/** Une seule copie, pour agir sur un athlète par le même chemin que sur le groupe. */
export function soloMember(
  athleteId: string,
  name: string,
  session: Workout | ScheduledStrength,
): GroupMember {
  const kind = 'sourceSessionId' in session ? 'strength' : 'course';
  return {
    athleteId,
    name,
    kind,
    session,
    canWrite: true,
    done: isDone(kind, session),
  };
}

function sourceOf(m: GroupMember): string | null {
  return m.kind === 'course'
    ? ((m.session as Workout).sourceTemplateId ?? null)
    : (m.session as ScheduledStrength).sourceSessionId;
}

/** Ce qu'une action de groupe peut toucher : prescriptible par ce coach, et encore à faire. */
export function editableMembers(s: GroupSession): GroupMember[] {
  return s.members.filter((m) => m.canWrite && !m.done);
}

/** Les séances d'un jour partagées par au moins deux athlètes (ou par l'unique athlète du groupe). */
export function groupSessionsOn(
  rows: GroupCalendarRow[],
  date: string,
  least = Math.min(2, rows.length),
): GroupSession[] {
  const clusters: GroupMember[][] = [];
  for (const row of rows) {
    const mine = [
      ...row.workouts.map((w) => memberOf(row, w, 'course')),
      ...row.strength.map((s) => memberOf(row, s, 'strength')),
    ].filter((m) => m.session.scheduledDate === date);
    for (const m of mine) {
      // Deux footings le même jour chez un athlète sont deux séances : jamais deux fois la même
      // personne dans un groupe de copies.
      const free = clusters.filter(
        (c) =>
          c[0].kind === m.kind && !c.some((x) => x.athleteId === m.athleteId),
      );
      const home =
        free.find((c) => c.some((x) => x.session.title === m.session.title)) ??
        free.find((c) =>
          c.some((x) => sourceOf(x) !== null && sourceOf(x) === sourceOf(m)),
        );
      if (home) home.push(m);
      else clusters.push([m]);
    }
  }
  return clusters
    .filter((c) => c.length >= least)
    .map((members) => ({
      key: `${members[0].kind}-${members[0].session.id}`,
      kind: members[0].kind,
      date,
      title: commonTitle(members),
      members,
      total: rows.length,
    }));
}

/** Le nom porté par le plus grand nombre : une séance renommée pour un seul ne rebaptise pas les autres. */
function commonTitle(members: GroupMember[]): string {
  const counts = new Map<string, number>();
  for (const m of members)
    counts.set(m.session.title, (counts.get(m.session.title) ?? 0) + 1);
  return [...counts].sort((a, b) => b[1] - a[1])[0][0];
}

/** « Marc », « Marc et Zoé », « Marc, Zoé et 3 autres ». */
export function namesLabel(names: string[]): string {
  if (names.length <= 1) return names[0] ?? '';
  if (names.length <= 3)
    return `${names.slice(0, -1).join(', ')} et ${names.at(-1)}`;
  return `${names.slice(0, 2).join(', ')} et ${names.length - 2} autres`;
}
