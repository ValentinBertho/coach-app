import { DatePipe, DecimalPipe } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  OnInit,
  computed,
  inject,
  signal,
} from '@angular/core';
import { Route, Router, RouterLink } from '@angular/router';
import { AdminPageUsage, AdminPageUsageRoute } from '../../core/models/admin.model';
import { AdminService } from '../../core/services/admin.service';
import { IconComponent } from '../../shared/components/icon/icon.component';
import { formatDuration, routeLabel, routeSpace } from './route-label';

type SpaceFilter = 'all' | 'coach' | 'athlete';

/**
 * Usage des écrans : où le temps passe, quels écrans personne n'ouvre, qui fait quoi.
 *
 * <p>Lecture d'une mesure volontairement sobre (cf. `UsageTrackerService` côté client et
 * `PageUsageService` côté serveur) : du temps actif cumulé par jour, par compte et par modèle de
 * route — ni URL, ni contenu, ni parcours minute par minute. Rappelé en bas de page, pour que
 * personne n'aille y chercher ce qu'elle ne contient pas.</p>
 */
@Component({
  selector: 'app-admin-usage',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [DatePipe, DecimalPipe, RouterLink, IconComponent],
  templateUrl: './admin-usage.component.html',
  styleUrls: ['./admin-list.scss', './admin-usage.component.scss'],
})
export class AdminUsageComponent implements OnInit {
  private readonly admin = inject(AdminService);
  private readonly router = inject(Router);

  readonly periods = [7, 30, 90];
  readonly days = signal(30);
  readonly space = signal<SpaceFilter>('all');
  readonly data = signal<AdminPageUsage | null>(null);
  readonly loading = signal(true);
  readonly failed = signal(false);
  readonly hovered = signal<{ day: string; seconds: number; users: number } | null>(null);

  readonly label = routeLabel;
  readonly duration = formatDuration;
  readonly spaceOf = routeSpace;

  readonly chartWidth = 600;
  readonly chartHeight = 140;

  readonly routes = computed(() => {
    const d = this.data();
    if (!d) return [];
    const s = this.space();
    return d.routes.filter((r) => s === 'all' || routeSpace(r.route) === s);
  });

  readonly maxRouteSeconds = computed(() =>
    Math.max(1, ...this.routes().map((r) => r.seconds)),
  );

  /**
   * Écrans déclarés dans l'application mais jamais ouverts sur la période. C'est la question
   * « pages inutiles » : le serveur ne peut pas y répondre, il ne connaît que ce qu'on a mesuré.
   */
  readonly neverOpened = computed(() => {
    const d = this.data();
    if (!d) return [];
    const seen = new Set(d.routes.map((r) => r.route));
    const s = this.space();
    return AdminUsageComponent.knownRoutes(this.router.config)
      .filter((r) => !seen.has(r))
      .filter((r) => s === 'all' || routeSpace(r) === s);
  });

  /** Écrans ouverts mais où l'on ne reste pas : moins de 10 s en moyenne par arrivée. */
  readonly bounced = computed(() =>
    this.routes()
      .filter((r) => r.views >= 5 && r.seconds / r.views < 10)
      .slice(0, 8),
  );

  readonly bars = computed(() => {
    const d = this.data();
    if (!d) return [];
    // Une barre par jour de la période, jours vides compris : un trou est une information.
    const byDay = new Map(d.daily.map((p) => [p.day, p]));
    const points: { day: string; seconds: number; users: number }[] = [];
    const start = new Date(d.since + 'T00:00:00');
    for (let i = 0; i < d.days; i++) {
      const date = new Date(start);
      date.setDate(start.getDate() + i);
      const key = AdminUsageComponent.isoDay(date);
      points.push(byDay.get(key) ?? { day: key, seconds: 0, users: 0 });
    }
    const max = Math.max(1, ...points.map((p) => p.seconds));
    const slot = this.chartWidth / points.length;
    return points.map((p, i) => {
      const h = Math.round((p.seconds / max) * this.chartHeight);
      return { p, x: i * slot + 1, width: Math.max(1, slot - 2), y: this.chartHeight - h, h };
    });
  });

  ngOnInit(): void {
    this.load();
  }

  setDays(days: number): void {
    this.days.set(days);
    this.load();
  }

  load(): void {
    this.loading.set(true);
    this.failed.set(false);
    this.admin.pageUsage(this.days()).subscribe({
      next: (d) => {
        this.data.set(d);
        this.loading.set(false);
      },
      error: () => {
        this.failed.set(true);
        this.loading.set(false);
      },
    });
  }

  share(r: AdminPageUsageRoute): number {
    return Math.round((r.seconds / this.maxRouteSeconds()) * 100);
  }

  perView(r: AdminPageUsageRoute): string {
    return r.views ? formatDuration(r.seconds / r.views) : '—';
  }

  roleLabel(role: string | null): string {
    switch (role) {
      case 'HEAD_COACH':
        return 'Coach principal';
      case 'COACH':
        return 'Coach';
      case 'ATHLETE':
        return 'Athlète';
      default:
        return '—';
    }
  }

  /** Modèles de route des espaces mesurés (coach `app/…`, athlète `athlete/…`). */
  static knownRoutes(config: Route[], prefix = ''): string[] {
    const out: string[] = [];
    for (const r of config) {
      if (r.redirectTo !== undefined || r.path === '**') continue;
      const path = [prefix, r.path].filter(Boolean).join('/');
      if (r.children?.length) {
        out.push(...AdminUsageComponent.knownRoutes(r.children, path));
      } else if (r.loadComponent || r.component) {
        out.push('/' + path);
      }
    }
    // Les retours d'autorisation (Strava, Garmin, COROS) ne s'ouvrent pas : on y passe une seconde.
    return [...new Set(out)].filter((p) => routeSpace(p) !== 'other' && !p.endsWith('/callback'));
  }

  private static isoDay(d: Date): string {
    const m = (d.getMonth() + 1).toString().padStart(2, '0');
    const day = d.getDate().toString().padStart(2, '0');
    return `${d.getFullYear()}-${m}-${day}`;
  }
}
