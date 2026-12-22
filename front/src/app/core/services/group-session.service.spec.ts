import { TestBed } from '@angular/core/testing';
import { Observable, of, throwError } from 'rxjs';
import { Workout } from '../models/workout.model';
import { GroupEditing } from './group-editing';
import { GroupOutcome, GroupSessionService } from './group-session.service';
import { StrengthService } from './strength.service';
import { TrainingGroupService } from './training-group.service';
import { UndoStackService } from './undo-stack.service';
import { WorkoutService } from './workout.service';

const DAY = '2026-07-08';
const blocks = (reps: number) => ({ warmup: [], main: [{ id: 'b', type: 'interval', reps }], cooldown: [] });

/**
 * Un groupe tenu en mémoire : on vérifie l'état des calendriers après coup, pas la liste des
 * appels. C'est ce que voit le coach.
 */
class FakeWorkouts {
  seq = 0;
  refuse = '';
  readonly all = new Map<string, any>();

  add(athleteId: string, over: object = {}): string {
    const id = `w${++this.seq}`;
    this.all.set(id, { id, athleteId, title: 'Seuil', scheduledDate: DAY, status: 'PLANNED', type: 'THRESHOLD',
      steps: [], notes: null, targetRpe: null, color: null, snapshot: blocks(6), ...over });
    return id;
  }
  private change(a: string, id: string, patch: object): Observable<any> {
    if (a === this.refuse) return throwError(() => new Error('403'));
    if (!this.all.has(id)) return throwError(() => new Error('404'));
    this.all.set(id, { ...this.all.get(id), ...patch });
    return of(this.all.get(id));
  }
  prescription = (_: string, id: string) => of(structuredClone(this.all.get(id)));
  reschedule = (a: string, id: string, scheduledDate: string) => this.change(a, id, { scheduledDate });
  updateStructure = (a: string, id: string, snapshot: object) => this.change(a, id, { snapshot });
  updateInstructions = (a: string, id: string, notes: string, rpe: number) =>
    this.change(a, id, { notes: notes || null, targetRpe: rpe || null });
  rename = (a: string, id: string, title: string) => this.change(a, id, { title });
  recolor = (a: string, id: string, color: string | null) => this.change(a, id, { color });
  delete = (a: string, id: string) => {
    if (a === this.refuse) return throwError(() => new Error('403'));
    return this.all.delete(id) ? of(undefined) : throwError(() => new Error('404'));
  };
  create = (a: string, r: object) => of(this.all.get(this.add(a, { snapshot: null, ...r })));

  of(athleteId: string): any {
    return [...this.all.values()].find((w) => w.athleteId === athleteId);
  }
}

describe('agir sur la séance de tout le groupe', () => {
  let db: FakeWorkouts;
  let service: GroupSessionService;
  let editing: GroupEditing;

  const members = () => [...db.all.values()].map((w) => ({
    athleteId: w.athleteId, name: w.athleteId, kind: 'course' as const,
    session: { ...w } as Workout, canWrite: true, done: false,
  }));
  const settle = (o: Observable<unknown>) => { let done = false; o.subscribe({ complete: () => (done = true) }); expect(done).toBe(true); };

  beforeEach(() => {
    db = new FakeWorkouts();
    TestBed.configureTestingModule({
      providers: [
        { provide: WorkoutService, useValue: db },
        { provide: StrengthService, useValue: {} },
        { provide: TrainingGroupService, useValue: {
          calendar: () => of({ athletes: ['Marc', 'Nina', 'Zoé'].map((n) => ({
            athleteId: n, firstName: n, lastName: '', canWrite: true, strength: [],
            workouts: [...db.all.values()].filter((w) => w.athleteId === n),
          })) }),
        } },
      ],
    });
    service = TestBed.inject(GroupSessionService);
    editing = new GroupEditing(service, TestBed.inject(UndoStackService));
  });

  it('déplace chez tous, et une seule annulation remet tout en place', () => {
    db.add('Marc'); db.add('Nina');
    let r!: GroupOutcome;
    service.move(members(), '2026-07-10', 'x').subscribe((o) => (r = o));
    expect([...db.all.values()].map((w) => w.scheduledDate)).toEqual(['2026-07-10', '2026-07-10']);
    settle(r.command!.undo());
    expect([...db.all.values()].map((w) => w.scheduledDate)).toEqual([DAY, DAY]);
  });

  it('un refus chez un athlète est nommé et n’arrête pas les autres', () => {
    db.add('Marc'); db.add('Nina'); db.refuse = 'Marc';
    let r!: GroupOutcome;
    service.move(members(), '2026-07-10', 'x').subscribe((o) => (r = o));
    expect(r.failed.map((m) => m.name)).toEqual(['Marc']);
    expect(db.of('Nina').scheduledDate).toBe('2026-07-10');
  });

  it('supprime chez tous puis rend à chacun SA version, annulée et rejouée', () => {
    db.add('Marc'); db.add('Zoé', { snapshot: blocks(4), notes: 'Genou', targetRpe: 5, color: '#123456' });
    let r!: GroupOutcome;
    service.remove(members(), 'x').subscribe((o) => (r = o));
    expect(db.all.size).toBe(0);
    settle(r.command!.undo());
    expect(db.of('Marc').snapshot).toEqual(blocks(6));
    expect(db.of('Zoé')).toEqual(jasmine.objectContaining({ snapshot: blocks(4), notes: 'Genou', targetRpe: 5, color: '#123456' }));
    settle(r.command!.redo());
    expect(db.all.size).toBe(0);
  });

  it('annule une suppression, puis le déplacement qui la précédait', () => {
    db.add('Marc');
    let moved!: GroupOutcome, removed!: GroupOutcome;
    service.move(members(), '2026-07-10', 'x').subscribe((o) => (moved = o));
    service.remove(members(), 'x').subscribe((o) => (removed = o));
    settle(removed.command!.undo());
    settle(moved.command!.undo());
    expect(db.of('Marc').scheduledDate).toBe(DAY);
    settle(moved.command!.redo());
    settle(removed.command!.redo());
    expect(db.all.size).toBe(0);
  });

  it('modifie les copies identiques et laisse la version adaptée à la main', () => {
    const id = db.add('Marc'); db.add('Nina'); db.add('Zoé', { snapshot: blocks(4) });
    editing.open('g', DAY, 'course', id).subscribe((c) => {
      // Comme l'éditeur : les blocs sont retouchés en place.
      (c.structure as any).main[0].reps = 8;
      settle(editing.save(c));
    });
    expect(db.of('Marc').snapshot).toEqual(blocks(8));
    expect(db.of('Nina').snapshot).toEqual(blocks(8));
    expect(db.of('Zoé').snapshot).toEqual(blocks(4));

    const [{ command, message }] = TestBed.inject(UndoStackService).takeOver();
    expect(message).toBe('« Seuil » modifiée pour 2 athlètes');
    settle(command.undo());
    expect(db.of('Nina').snapshot).toEqual(blocks(6));
  });

  it('remplace la version adaptée quand le coach le demande, et sait la rendre', () => {
    const id = db.add('Marc'); db.add('Zoé', { snapshot: blocks(4), notes: 'Genou' });
    editing.open('g', DAY, 'course', id).subscribe((c) => {
      editing.includeAdapted.set(true);
      settle(editing.save(c));
    });
    expect(db.of('Zoé')).toEqual(jasmine.objectContaining({ snapshot: blocks(6), notes: null }));
    settle(TestBed.inject(UndoStackService).takeOver()[0].command.undo());
    expect(db.of('Zoé')).toEqual(jasmine.objectContaining({ snapshot: blocks(4), notes: 'Genou' }));
  });

  it('ne réécrit pas une séance déjà faite', () => {
    const id = db.add('Marc'); db.add('Nina', { status: 'COMPLETED' });
    editing.open('g', DAY, 'course', id).subscribe((c) => settle(editing.save({ ...c, title: 'Seuil long' })));
    expect(db.of('Marc').title).toBe('Seuil long');
    expect(db.of('Nina').title).toBe('Seuil');
    expect(editing.edit()!.done.map((m) => m.name)).toEqual(['Nina']);
  });

  it('ouvre la version la plus répandue', () => {
    db.add('Zoé', { snapshot: blocks(4) }); db.add('Marc'); db.add('Nina');
    let name = '';
    service.mostCommon(members()).subscribe((m) => (name = m.name));
    expect(name).toBe('Marc');
  });

  it('échoue franchement si rien n’a pu être enregistré', () => {
    const id = db.add('Marc'); db.refuse = 'Marc';
    let failed = false;
    editing.open('g', DAY, 'course', id).subscribe((c) =>
      editing.save({ ...c, title: 'Autre' }).subscribe({ error: () => (failed = true) }));
    expect(failed).toBe(true);
  });
});
