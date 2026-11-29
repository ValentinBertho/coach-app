import { ZoneBand } from '../../../core/models/activity.model';
import { bandIndexFor, zoneColor } from './activity-chart-zones';

const band = (min: number, max: number, color: string | null = null): ZoneBand => ({
  zoneId: `${min}`, zoneName: `${min}-${max}`, color, min, max,
});

describe('activity-chart-zones', () => {
  // Allure en s/km : la zone lente a les grandes valeurs.
  const pace = [band(330, 400), band(290, 330), band(260, 290)];

  it('place une valeur dans la zone qui la contient', () => {
    expect(bandIndexFor(pace, 300)).toBe(1);
    expect(bandIndexFor(pace, 270)).toBe(2);
  });

  it('rattache une valeur hors bornes à la zone la plus proche', () => {
    expect(bandIndexFor(pace, 240)).toBe(2);
    expect(bandIndexFor(pace, 500)).toBe(0);
  });

  it('accepte des bornes données à l\'envers', () => {
    expect(bandIndexFor([band(400, 330)], 350)).toBe(0);
  });

  it('prend la couleur du coach, sinon la palette du thème', () => {
    expect(zoneColor(band(1, 2, '#123456'), 0)).toBe('#123456');
    expect(zoneColor(band(1, 2), 1)).toBe('var(--zone-2)');
    expect(zoneColor(band(1, 2), 9)).toBe('var(--zone-5)');
  });
});
