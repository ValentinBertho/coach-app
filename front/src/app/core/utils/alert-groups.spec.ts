import { CoachAlert } from '../services/coach-dashboard.service';
import { groupAlerts } from './alert-groups';

describe('groupAlerts', () => {
  const alert = (athleteId: string, type: string) =>
    ({ athleteId, athleteName: athleteId, type, title: type, severity: 'RED' }) as unknown as CoachAlert;

  it('donne une ligne par athlète, avec la raison la plus urgente en premier', () => {
    const groups = groupAlerts([alert('chloe', 'PAIN'), alert('julie', 'FATIGUE'), alert('chloe', 'ACWR_HIGH')]);
    expect(groups.map((g) => g.athleteId)).toEqual(['chloe', 'julie']);
    expect(groups[0].main.type).toBe('PAIN');
    expect(groups[0].others.map((o) => o.type)).toEqual(['ACWR_HIGH']);
  });

  it('ne donne rien sans alerte', () => {
    expect(groupAlerts([])).toEqual([]);
  });
});
