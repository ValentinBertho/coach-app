import { ZoneBand } from '../../../core/models/activity.model';

/** Courbe colorée selon les zones de l'athlète. */
export type ZoneColoring = 'PACE' | 'HR' | 'NONE';

/**
 * Index de la zone qui contient la valeur, ou à défaut de la plus proche — même règle que le
 * calcul serveur du temps en zone (TimeInZoneService.bestBand), pour que la couleur de la courbe
 * et la barre de temps en zone ne se contredisent jamais.
 */
export function bandIndexFor(bands: ZoneBand[], value: number): number {
  let nearest = 0;
  let best = Number.POSITIVE_INFINITY;
  for (let i = 0; i < bands.length; i++) {
    const lo = Math.min(bands[i].min, bands[i].max);
    const hi = Math.max(bands[i].min, bands[i].max);
    if (value >= lo && value <= hi) return i;
    const d = value < lo ? lo - value : value - hi;
    if (d < best) {
      best = d;
      nearest = i;
    }
  }
  return nearest;
}

/** Couleur de la zone telle que le coach l'a définie, sinon la palette Z1…Z5 du thème. */
export function zoneColor(band: ZoneBand | undefined, index: number): string {
  return band?.color || `var(--zone-${Math.min(index + 1, 5)})`;
}
