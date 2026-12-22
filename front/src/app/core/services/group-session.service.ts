import { Injectable, inject } from '@angular/core';
import {
  Observable,
  catchError,
  concat,
  defer,
  from,
  last,
  map,
  mergeMap,
  of,
  switchMap,
  tap,
  throwError,
  toArray,
} from 'rxjs';
import { SessionStructure } from '../models/course.model';
import { ScheduledStrength, StrengthStructure } from '../models/strength.model';
import { Workout } from '../models/workout.model';
import {
  GroupMember,
  GroupSession,
  editableMembers,
  groupSessionsOn,
} from '../utils/group-session';
import { StrengthService } from './strength.service';
import { TrainingGroupService } from './training-group.service';
import { UndoCommand } from './undo-stack.service';
import { WorkoutService } from './workout.service';

/** Ce qu'un coach écrit dans une séance ; les champs course restent vides sur du renforcement. */
export interface SessionContent {
  readonly title: string;
  readonly structure: SessionStructure | StrengthStructure | null;
  readonly notes?: string | null;
  readonly targetRpe?: number | null;
  readonly color?: string | null;
}

/** Une copie et son contenu au moment où on l'a lue — de quoi la remettre en l'état. */
export interface MemberContent {
  readonly member: GroupMember;
  readonly content: SessionContent;
}

/** Une séance de groupe ouverte en modification. */
export interface GroupEdit {
  /** La copie affichée dans l'éditeur. */
  readonly reference: MemberContent;
  /** Celles qui portent le même contenu : la modification les suit. */
  readonly same: MemberContent[];
  /** Celles que le coach a adaptées à la main : laissées telles quelles, sauf demande. */
  readonly adapted: MemberContent[];
  readonly done: GroupMember[];
  readonly readOnly: GroupMember[];
}

/** Bilan d'une action de groupe : ce qui est passé, ce qui ne l'est pas. */
export interface GroupOutcome {
  readonly done: GroupMember[];
  readonly failed: GroupMember[];
  /** Nul quand rien n'est passé : il n'y a alors rien à annuler. */
  readonly command: UndoCommand | null;
}

/** Requêtes simultanées : un groupe de trente athlètes ne doit pas en lancer trente d'un coup. */
const PARALLEL = 5;

/**
 * Agir sur la même séance chez plusieurs athlètes : déplacer, supprimer, modifier.
 *
 * <p>Chaque copie passe par la route de <b>son</b> athlète : le droit d'écriture y est vérifié et
 * les allures recalculées pour lui. Un échec chez l'un n'arrête pas les autres — il est nommé dans
 * le bilan — et l'annulation ne défait que ce qui a été fait.</p>
 */
@Injectable({ providedIn: 'root' })
export class GroupSessionService {
  private readonly workouts = inject(WorkoutService);
  private readonly strength = inject(StrengthService);
  private readonly groups = inject(TrainingGroupService);

  /**
   * Séances recréées par une annulation : ancien identifiant → nouveau. Les actions plus anciennes
   * de la pile visent toujours l'ancien ; sans ce fil, défaire une suppression puis le déplacement
   * qui la précédait échouait, et la pile restait bloquée dessus.
   */
  private readonly renamed = new Map<string, string>();

  /** L'identifiant actuel d'une séance, même recréée depuis. */
  idOf(id: string): string {
    let current = id;
    for (let next; (next = this.renamed.get(current)); ) current = next;
    return current;
  }

  /** `newId` a pris la place de `oldId`. */
  replaced(oldId: string, newId: string): void {
    this.renamed.set(this.idOf(oldId), newId);
  }

  // --- Déplacer ------------------------------------------------------------------------------

  move(
    members: GroupMember[],
    date: string,
    label: string,
  ): Observable<GroupOutcome> {
    return this.each(members, (m) => this.reschedule(m, date)).pipe(
      map(({ done, failed }) => ({
        done,
        failed,
        command: done.length
          ? {
              label,
              undo: () =>
                this.every(done, (m) =>
                  this.reschedule(m, m.session.scheduledDate),
                ),
              redo: () => this.every(done, (m) => this.reschedule(m, date)),
            }
          : null,
      })),
    );
  }

  private reschedule(m: GroupMember, date: string): Observable<unknown> {
    const id = this.idOf(m.session.id);
    return m.kind === 'course'
      ? this.workouts.reschedule(m.athleteId, id, date)
      : this.strength.rescheduleScheduled(m.athleteId, id, date);
  }

  // --- Supprimer -----------------------------------------------------------------------------

  /** Supprime, après avoir relu chaque copie : sans son contenu, l'annulation la rendrait vide. */
  remove(members: GroupMember[], label: string): Observable<GroupOutcome> {
    return this.every(members, (m) => this.read(m)).pipe(
      switchMap((snaps) =>
        this.each(members, (m) => this.delete(m.kind, m.athleteId, m.session.id)).pipe(
          map(({ done, failed }) => {
            const gone = snaps.filter((s) => done.includes(s.member));
            return {
              done,
              failed,
              command: gone.length
                ? {
                    label,
                    undo: () => this.every(gone, (s) => this.recreate(s)),
                    redo: () =>
                      this.every(done, (m) =>
                        this.delete(m.kind, m.athleteId, m.session.id),
                      ),
                  }
                : null,
            };
          }),
        ),
      ),
    );
  }

  delete(
    kind: 'course' | 'strength',
    athleteId: string,
    id: string,
  ): Observable<unknown> {
    return kind === 'course'
      ? this.workouts.delete(athleteId, this.idOf(id))
      : this.strength.deleteScheduled(athleteId, this.idOf(id));
  }

  /** Recrée une séance supprimée, contenu compris, et rend son nouvel identifiant. */
  recreate(snap: MemberContent): Observable<string> {
    const { member, content } = snap;
    if (member.kind === 'strength') {
      return this.strength
        .createAdHocScheduled(member.athleteId, {
          date: member.session.scheduledDate,
          title: content.title,
          fieldsPreset: 'AVANCE',
        })
        .pipe(
          tap((s) => this.replaced(member.session.id, s.id)),
          switchMap((s) =>
            this.write(member, s.id, { structure: content.structure }).pipe(
              map(() => s.id),
            ),
          ),
        );
    }
    const w = member.session as Workout;
    return this.workouts
      .create(member.athleteId, {
        scheduledDate: w.scheduledDate,
        type: w.type,
        title: content.title,
        notes: content.notes ?? null,
        targetDistanceM: w.targetDistanceM,
        targetDurationS: w.targetDurationS,
        steps: (w.steps ?? []).map((st) => ({
          stepType: st.stepType,
          repetitions: st.repetitions,
          zone: st.zone,
          distanceM: st.distanceM,
          durationS: st.durationS,
          notes: st.notes,
        })),
      })
      .pipe(
        tap((created) => this.replaced(member.session.id, created.id)),
        switchMap((created) =>
          this.write(member, created.id, {
            // Une séance sans bloc garde ses volumes écrits : réenregistrer une structure vide
            // ne lui apporterait rien.
            ...(isEmptyStructure(content.structure)
              ? {}
              : { structure: content.structure }),
            ...(content.targetRpe
              ? { notes: content.notes, targetRpe: content.targetRpe }
              : {}),
            ...(content.color ? { color: content.color } : {}),
          }).pipe(map(() => created.id)),
        ),
      );
  }

  // --- Modifier ------------------------------------------------------------------------------

  /**
   * La copie à montrer quand on modifie pour tous : la version la plus répandue. Ouvrir celle du
   * premier de la liste pouvait tomber sur la version adaptée d'un seul athlète.
   */
  mostCommon(members: GroupMember[]): Observable<GroupMember> {
    return this.every(members, (m) => this.read(m)).pipe(
      map((all) => {
        const count = (c: MemberContent) =>
          all.filter((o) => sameContent(o.content, c.content)).length;
        return all.reduce((best, c) => (count(c) > count(best) ? c : best))
          .member;
      }),
    );
  }

  /** Relit la séance de groupe dont `sessionId` est une copie, et trie les copies. */
  open(
    groupId: string,
    date: string,
    kind: 'course' | 'strength',
    sessionId: string,
  ): Observable<GroupEdit> {
    return this.groups.calendar(groupId, date, date).pipe(
      switchMap((c) => {
        const session = groupSessionsOn(c.athletes, date, 1).find(
          (s) =>
            s.kind === kind && s.members.some((m) => m.session.id === sessionId),
        );
        if (!session) return throwError(() => new Error('Séance de groupe introuvable'));
        return this.sort(session, sessionId);
      }),
    );
  }

  private sort(s: GroupSession, sessionId: string): Observable<GroupEdit> {
    return this.every(editableMembers(s), (m) => this.read(m)).pipe(
      map((all) => {
        const reference = all.find((c) => c.member.session.id === sessionId);
        if (!reference) throw new Error('Séance non modifiable');
        const same = all.filter((c) => sameContent(c.content, reference.content));
        return {
          reference,
          same,
          adapted: all.filter((c) => !same.includes(c)),
          done: s.members.filter((m) => m.done),
          readOnly: s.members.filter((m) => !m.done && !m.canWrite),
        };
      }),
    );
  }

  /**
   * Écrit chez chacun ce qui a changé, et rien d'autre. Une version adaptée n'est touchée que si
   * le coach l'a demandé ; elle devient alors celle de tout le monde.
   */
  apply(
    edit: GroupEdit,
    next: SessionContent,
    includeAdapted: boolean,
  ): Observable<GroupOutcome> {
    const before = edit.reference.content;
    const change = changedFields(before, next);
    const targets = [...edit.same, ...(includeAdapted ? edit.adapted : [])];
    const byMember = new Map(targets.map((t) => [t.member, t.content]));
    const put = (m: GroupMember) => {
      const own = byMember.get(m)!;
      if (!edit.adapted.some((a) => a.member === m))
        return this.write(m, m.session.id, change, own);
      // La couleur est un repère du coach : elle ne suit que s'il vient de la changer.
      const { color: _, ...rest } = changedFields(own, next);
      return this.write(
        m,
        m.session.id,
        'color' in change ? { ...rest, color: change.color } : rest,
        own,
      );
    };
    return this.each([...byMember.keys()], put).pipe(
      map(({ done, failed }) => ({
        done,
        failed,
        command: done.length
          ? {
              label: 'la modification de la séance du groupe',
              undo: () =>
                this.every(done, (m) => {
                  const old = byMember.get(m)!;
                  return this.write(
                    m,
                    m.session.id,
                    changedFields(next, old),
                    old,
                  );
                }),
              redo: () => this.every(done, put),
            }
          : null,
      })),
    );
  }

  /** Contenu actuel d'une copie. */
  read(member: GroupMember): Observable<MemberContent> {
    if (member.kind === 'strength') {
      return this.strength
        .scheduledPrescription(member.athleteId, member.session.id)
        .pipe(
          map((rx) => ({
            member,
            content: {
              title: member.session.title,
              structure: rx?.snapshot ?? null,
            },
          })),
        );
    }
    return this.workouts.prescription(member.athleteId, member.session.id).pipe(
      map((rx) => ({
        member,
        content: {
          title: member.session.title,
          structure: rx?.snapshot ?? null,
          notes: rx?.notes ?? null,
          targetRpe: rx?.targetRpe ?? null,
          color: rx?.color ?? null,
        },
      })),
    );
  }

  /** N'écrit que les champs présents dans `change`, l'un après l'autre (même séance côté serveur). */
  private write(
    m: GroupMember,
    id: string,
    change: Partial<SessionContent>,
    current: SessionContent = { title: '', structure: null },
  ): Observable<unknown> {
    const steps: Observable<unknown>[] = [];
    id = this.idOf(id);
    if (m.kind === 'strength') {
      if (change.structure)
        steps.push(
          this.strength.updateScheduledStructure(
            m.athleteId,
            id,
            change.structure as StrengthStructure,
          ),
        );
      if (change.title)
        steps.push(this.strength.renameScheduled(m.athleteId, id, change.title));
    } else {
      if (change.structure)
        steps.push(
          this.workouts.updateStructure(
            m.athleteId,
            id,
            change.structure as SessionStructure,
          ),
        );
      if ('notes' in change || 'targetRpe' in change) {
        const notes = 'notes' in change ? change.notes : current.notes;
        const rpe = 'targetRpe' in change ? change.targetRpe : current.targetRpe;
        steps.push(
          this.workouts.updateInstructions(m.athleteId, id, notes ?? '', rpe ?? 0),
        );
      }
      if (change.title)
        steps.push(this.workouts.rename(m.athleteId, id, change.title));
      if ('color' in change)
        steps.push(this.workouts.recolor(m.athleteId, id, change.color ?? null));
    }
    return steps.length ? concat(...steps).pipe(last(null, null)) : of(null);
  }

  // --- Exécution -----------------------------------------------------------------------------

  /** Tout ou erreur : sert aux lectures et aux annulations. Rend les résultats dans l'ordre. */
  every<T, R>(items: T[], op: (item: T) => Observable<R>): Observable<R[]> {
    return from(items).pipe(
      mergeMap((it, i) => op(it).pipe(last(null, null as R), map((r) => ({ i, r }))), PARALLEL),
      toArray(),
      map((all) => all.sort((a, b) => a.i - b.i).map((x) => x.r)),
    );
  }

  /** Chacun pour soi : un refus chez un athlète est rapporté, il n'interrompt pas les autres. */
  private each(
    members: GroupMember[],
    op: (m: GroupMember) => Observable<unknown>,
  ): Observable<{ done: GroupMember[]; failed: GroupMember[] }> {
    return this.every(members, (m) =>
      defer(() => op(m)).pipe(
        last(null, null),
        map(() => true),
        catchError(() => of(false)),
      ),
    ).pipe(
      map((ok) => ({
        done: members.filter((_, i) => ok[i]),
        failed: members.filter((_, i) => !ok[i]),
      })),
    );
  }
}

function isEmptyStructure(
  s: SessionStructure | StrengthStructure | null,
): boolean {
  if (!s) return true;
  return 'blocks' in s
    ? !s.blocks.length
    : !s.warmup?.length && !s.main?.length && !s.cooldown?.length;
}

const FIELDS = ['title', 'structure', 'notes', 'targetRpe', 'color'] as const;

/** Vide, nul ou absent : pour un coach, c'est la même chose — rien d'écrit. */
function norm(v: unknown): string {
  return JSON.stringify(v === undefined || v === '' || v === 0 ? null : v);
}

/** Les champs de `next` qui diffèrent de `before`. */
export function changedFields(
  before: SessionContent,
  next: SessionContent,
): Partial<SessionContent> {
  return Object.fromEntries(
    FIELDS.filter((f) => f in next && norm(before[f]) !== norm(next[f])).map(
      (f) => [f, next[f]],
    ),
  );
}

/** Même prescription ? La couleur n'en fait pas partie : c'est un repère du coach. */
export function sameContent(a: SessionContent, b: SessionContent): boolean {
  return (['title', 'structure', 'notes', 'targetRpe'] as const).every(
    (f) => norm(a[f]) === norm(b[f]),
  );
}
