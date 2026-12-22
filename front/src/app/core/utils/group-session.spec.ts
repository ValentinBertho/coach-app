import { Workout } from '../models/workout.model';
import { GroupCalendarRow } from '../services/training-group.service';
import { editableMembers, groupSessionsOn, namesLabel } from './group-session';

const DAY = '2026-07-08';

function run(id: string, title: string, extra: Partial<Workout> = {}): Workout {
  return { id, title, scheduledDate: DAY, status: 'PLANNED', type: 'THRESHOLD', ...extra } as Workout;
}
function row(name: string, workouts: Workout[], canWrite = true): GroupCalendarRow {
  return { athleteId: name, firstName: name, lastName: 'T', canWrite, workouts, strength: [] };
}

/** Rien ne relie les copies côté serveur : c'est ici qu'on décide ce qui est « la même séance ». */
describe('séances communes à un groupe', () => {
  it('réunit les séances de même nom, le même jour', () => {
    const [s, ...rest] = groupSessionsOn(
      [row('Marc', [run('1', 'Seuil')]), row('Zoé', [run('2', 'Seuil')]), row('Nina', [])], DAY);
    expect(rest).toEqual([]);
    expect(s.members.map((m) => m.name)).toEqual(['Marc', 'Zoé']);
    expect(s.total).toBe(3);
  });

  it('suit le modèle quand la séance a été renommée pour un seul, et garde le nom commun', () => {
    const [s] = groupSessionsOn([
      row('Zoé', [run('2', 'Seuil doux', { sourceTemplateId: 't' })]),
      row('Marc', [run('1', 'Seuil', { sourceTemplateId: 't' })]),
      row('Nina', [run('3', 'Seuil', { sourceTemplateId: 't' })]),
    ], DAY);
    expect(s.members.length).toBe(3);
    expect(s.title).toBe('Seuil');
  });

  it('ne réunit pas deux séances sans rapport, ni deux séances d’un même athlète', () => {
    expect(groupSessionsOn([row('Marc', [run('1', 'Seuil')]), row('Zoé', [run('2', 'Footing')])], DAY)).toEqual([]);
    expect(groupSessionsOn([row('Marc', [run('1', 'Footing'), run('2', 'Footing')]), row('Zoé', [])], DAY)).toEqual([]);
  });

  it('écarte ce qui est déjà fait ou en lecture seule', () => {
    const [s] = groupSessionsOn([
      row('Marc', [run('1', 'Seuil', { status: 'COMPLETED' })]),
      row('Zoé', [run('2', 'Seuil')], false),
      row('Nina', [run('3', 'Seuil')]),
    ], DAY);
    expect(editableMembers(s).map((m) => m.name)).toEqual(['Nina']);
  });

  it('nomme sans dérouler tout le groupe', () => {
    expect(namesLabel(['Marc', 'Zoé'])).toBe('Marc et Zoé');
    expect(namesLabel(['A', 'B', 'C', 'D'])).toBe('A, B et 2 autres');
  });
});
