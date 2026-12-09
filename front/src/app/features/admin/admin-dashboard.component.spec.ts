import { CockpitKpi } from '../../core/models/admin.model';
import { formatKpi, sparkline, toTile } from './admin-dashboard.component';

function kpi(over: Partial<CockpitKpi> = {}): CockpitKpi {
  return {
    key: 'coaches-active',
    label: 'Coachs actifs',
    hint: '',
    value: 12,
    previous: 9,
    unit: 'count',
    target: null,
    points: Array.from({ length: 12 }, (_, i) => ({
      weekStart: `2026-09-${String(i + 1).padStart(2, '0')}`,
      value: i,
      partial: i === 11,
    })),
    detail: null,
    link: '/admin/users',
    ...over,
  };
}

describe('Cockpit du tableau de bord', () => {
  it('formate nombres et pourcentages, et nomme l’absence de valeur', () => {
    expect(formatKpi(0.734, 'percent')).toBe('73\u202f%');
    expect(formatKpi(null, 'count')).toBe('—');
    expect(formatKpi(Number.NaN, 'count')).toBe('—');
  });

  it('calcule l’écart avec la période précédente et l’atteinte de la cible', () => {
    const t = toTile(kpi({ target: 14 }));
    expect(t.value).toBe('12');
    expect(t.delta).toBe('+3');
    expect(t.trend).toBe('up');
    expect(t.targetState).toBe('near');

    const p = toTile(kpi({ unit: 'percent', value: 0.5, previous: 0.6, target: 0.5 }));
    expect(p.delta).toBe('−10 pt');
    expect(p.trend).toBe('down');
    expect(p.targetState).toBe('met');
  });

  it('ne lève jamais sur une réponse incomplète', () => {
    const broken = { key: 'paid-clubs', value: null, previous: null } as unknown as CockpitKpi;
    const t = toTile(broken);
    expect(t.value).toBe('—');
    expect(t.delta).toBeNull();
    expect(t.spark).toBeNull();
  });

  it('coupe la courbe sur une semaine sans valeur au lieu de tomber à zéro', () => {
    const k = kpi();
    k.points[5] = { ...k.points[5], value: null };
    const s = sparkline(k)!;
    expect(s.line.match(/M/g)?.length).toBe(2);
    expect(s.dots.some((d) => d.partial)).toBeTrue();
  });

  it('trace la ligne de cible', () => {
    const s = sparkline(kpi({ target: 20 }))!;
    expect(s.targetY).not.toBeNull();
  });
});
