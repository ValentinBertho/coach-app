import { ActivatedRouteSnapshot } from '@angular/router';
import { UsageTrackerService } from '../../core/services/usage-tracker.service';
import { formatDuration, routeLabel, routeSpace } from './route-label';
import { AdminUsageComponent } from './admin-usage.component';

/** Un faux instantané de route : seules `routeConfig.path` et `firstChild` sont lues. */
function snapshot(paths: (string | undefined)[]): ActivatedRouteSnapshot {
  let child: unknown = null;
  for (const path of [...paths].reverse()) {
    child = { routeConfig: path === undefined ? null : { path }, firstChild: child };
  }
  return child as ActivatedRouteSnapshot;
}

describe('Mesure d’usage : modèles de route et libellés', () => {
  it('rend le modèle déclaré, jamais l’identifiant réel', () => {
    const root = snapshot([undefined, 'app', 'athletes/:athleteId', 'zones']);
    expect(UsageTrackerService.routePattern(root)).toBe('/app/athletes/:athleteId/zones');
  });

  it('ignore les segments vides et nomme le joker', () => {
    expect(UsageTrackerService.routePattern(snapshot([undefined, 'app', '']))).toBe('/app');
    expect(UsageTrackerService.routePattern(snapshot([undefined, '**']))).toBe('/not-found');
  });

  it('traduit un modèle en libellé lisible', () => {
    expect(routeLabel('/app/athletes/:athleteId/zones')).toBe('Coach › Athlètes › Zones');
    expect(routeLabel('/athlete')).toBe('Athlète › Accueil');
    expect(routeSpace('/app/calendar')).toBe('coach');
    expect(routeSpace('/athlete/today')).toBe('athlete');
  });

  it('formate une durée', () => {
    expect(formatDuration(35)).toBe('35 s');
    expect(formatDuration(240)).toBe('4 min');
    expect(formatDuration(4320)).toBe('1 h 12');
  });

  it('énumère les écrans des espaces mesurés, sans redirections', () => {
    const routes = AdminUsageComponent.knownRoutes([
      { path: 'login', loadComponent: () => Promise.resolve(class {}) },
      {
        path: 'app',
        children: [
          { path: '', loadComponent: () => Promise.resolve(class {}) },
          { path: 'old', redirectTo: 'calendar' },
          { path: 'calendar', loadComponent: () => Promise.resolve(class {}) },
        ],
      },
    ]);
    expect(routes).toEqual(['/app', '/app/calendar']);
  });
});
