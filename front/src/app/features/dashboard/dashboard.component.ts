import { DatePipe } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  OnInit,
  computed,
  inject,
  signal,
} from '@angular/core';
import { IconComponent } from '../../shared/components/icon/icon.component';
import { RouterLink } from '@angular/router';
import { forkJoin, of, switchMap, catchError } from 'rxjs';
import { AuthService } from '../../core/services/auth.service';
import { GroupAnalytics, TrainingGroupService } from '../../core/services/training-group.service';
import {
  AthleteForm,
  CoachAlert,
  CoachDashboard,
  CoachDashboardService,
  CoachFormDashboard,
  FormStatus,
} from '../../core/services/coach-dashboard.service';
import { groupAlerts } from '../../core/utils/alert-groups';
import { GettingStartedComponent } from './getting-started.component';
import {
  MetricCardComponent,
  SegmentedControlComponent,
  type SegmentOption,
} from '../../shared/components/ui';
import { RevealDirective } from '../../shared/directives/reveal.directive';
import {
  CoachScope,
  CoachScopeService,
} from '../../core/services/coach-scope.service';

type Scope = CoachScope;

/**
 * Tableau de bord du coach : chiffres clés, forme du club, groupes, prochaines courses. Câblé sur CoachDashboardService (données
 * réelles, scope club). L'état de forme est calculé backend (formStatus).
 */
@Component({
  selector: 'app-dashboard',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    IconComponent,
    RouterLink,
    DatePipe,
    GettingStartedComponent,
    MetricCardComponent,
    SegmentedControlComponent,
    RevealDirective,
  ],
  templateUrl: './dashboard.component.html',
  styleUrl: './dashboard.component.scss',
})
export class DashboardComponent implements OnInit {
  private readonly auth = inject(AuthService);
  private readonly dashboardService = inject(CoachDashboardService);
  private readonly scopeStore = inject(CoachScopeService);
  private readonly groupService = inject(TrainingGroupService);

  /**
   * Tendance par groupe sur les 4 dernières semaines : volume réalisé/prévu et adhérence.
   *
   * <p>Le tableau de bord recopiait Ma journée (alertes, retours) et ne donnait, pour le reste,
   * que des effectifs (Route : 7, Trail : 3). Ma journée sert à agir ; ici, on regarde comment
   * le club tient son plan, groupe par groupe.</p>
   */
  readonly groupTrends = signal<GroupAnalytics[]>([]);

  readonly user = this.auth.currentUser;
  readonly data = signal<CoachDashboard | null>(null);
  readonly form = signal<CoachFormDashboard | null>(null);
  readonly alerts = signal<CoachAlert[]>([]);
  readonly loading = signal(true);

  /**
   * Première ouverture : aucun athlète actif. Le cockpit est alors remplacé par les étapes de
   * démarrage — piloter zéro athlète n'a pas de sens, et « Tout le monde est en forme » sur une
   * liste vide est trompeur.
   */
  readonly firstRun = computed(() => this.data()?.activeAthletes === 0);

  /**
   * Les étapes de démarrage. Elles disparaissaient à la création du premier athlète, alors que la
   * suite — un chrono, une séance — restait à faire et que rien ne l'indiquait plus.
   */
  readonly gettingStarted = computed(() => this.data()?.gettingStarted ?? null);

  private readonly allAthletes = computed<AthleteForm[]>(() => {
    const f = this.form();
    return f ? [...f.routeAthletes, ...f.trailAthletes] : [];
  });

  /** Les mêmes athlètes, dans le même ordre, que la liste de « Ma journée ». */
  readonly toSee = computed(() => groupAlerts(this.alerts()));

  /** « Chloé Dubois, Julie Martin et 2 autres » */
  readonly toSeeNames = computed(() => {
    const names = this.toSee().map((g) => g.athleteName);
    const rest = names.length - 3;
    return rest > 0
      ? `${names.slice(0, 3).join(', ')} et ${rest} autre${rest > 1 ? 's' : ''}`
      : names.join(', ');
  });

  /** Répartition de la forme sur tout le périmètre. */
  readonly formCounts = computed(() => {
    const c = { GREEN: 0, ORANGE: 0, RED: 0, STALE: 0 } as Record<
      FormStatus,
      number
    >;
    for (const a of this.allAthletes()) c[a.formStatus]++;
    return c;
  });

  // --- Périmètre (scope) : le même que « Ma journée » et la pastille du menu ---
  readonly scope = this.scopeStore.scope;
  // Un coach indépendant n'a qu'un périmètre : le sélecteur disparaît (cf. CoachScopeService).
  readonly scopeOptions = computed<SegmentOption[]>(() =>
    this.scopeStore.choosable()
      ? [
          { value: 'all', label: 'Tout le club' },
          { value: 'mine', label: 'Mes athlètes' },
          { value: 'private', label: 'Privés' },
          { value: 'club', label: 'Club' },
        ]
      : [],
  );
  readonly showScope = this.scopeStore.choosable;

  ngOnInit(): void {
    this.load();
  }

  /** Tout le cockpit suit le périmètre : KPI, jauge de forme et alertes. */
  load(): void {
    this.dashboardService.get(this.scope()).subscribe({
      next: (d) => this.data.set(d),
      complete: () => this.loading.set(false),
    });
    this.dashboardService.form(this.scope()).subscribe((f) => this.form.set(f));
    this.dashboardService.alerts(this.scope()).subscribe({
      next: (a) => this.alerts.set(a),
      error: () => this.alerts.set([]),
    });
    this.groupService
      .list()
      .pipe(
        switchMap((groups) =>
          groups.length
            ? forkJoin(
                groups.slice(0, 8).map((g) =>
                  this.groupService.analytics(g.id, 4).pipe(catchError(() => of(null))),
                ),
              )
            : of([]),
        ),
        catchError(() => of([])),
      )
      .subscribe((rows) =>
        this.groupTrends.set(
          (rows as (GroupAnalytics | null)[]).filter(
            (r): r is GroupAnalytics => !!r && r.athleteCount > 0,
          ),
        ),
      );
  }

  /** Part du volume prévu réellement couru, bornée à 100 pour la barre. */
  trendPct(g: GroupAnalytics): number {
    const p = g.totals.plannedKm;
    return p > 0 ? Math.min(100, Math.round((g.totals.realizedKm / p) * 100)) : 0;
  }

  km(v: number): string {
    return Math.round(v).toLocaleString('fr-FR');
  }

  setScope(value: string): void {
    this.scopeStore.set(value as Scope);
    this.load();
    this.dashboardService.refreshPendingReviews().subscribe({ error: () => undefined });
  }

  countdown(days: number): string {
    return days > 0 ? `J-${days}` : days === 0 ? 'Jour J' : 'passée';
  }
}
