import { DatePipe, Location } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  input,
  signal,
} from '@angular/core';
import { Router, RouterLink } from '@angular/router';
import { Activity, activityCategoryLabel } from '../../core/models/activity.model';
import { Workout } from '../../core/models/workout.model';
import { ActivityService } from '../../core/services/activity.service';
import { ToastService } from '../../core/services/toast.service';
import { WorkoutService } from '../../core/services/workout.service';
import { ActivityChartComponent } from '../../shared/components/activity-chart/activity-chart.component';
import { ActivityLapsComponent } from '../../shared/components/activity-laps/activity-laps.component';
import { ActivityRouteMapComponent } from '../../shared/components/activity-route-map/activity-route-map.component';
import { FeedbackRecapComponent } from '../../shared/components/feedback-recap/feedback-recap.component';
import { IconComponent } from '../../shared/components/icon/icon.component';
import {
  RealizedStats,
  SessionStatsComponent,
} from '../../shared/components/session-stats/session-stats.component';
import { TimeInZoneBarComponent } from '../../shared/components/time-in-zone-bar/time-in-zone-bar.component';

/**
 * Une sortie lue pour elle-même, rattachée ou non à une séance.
 *
 * <p><b>Pourquoi.</b> Un footing improvisé, une course, une sortie que le coach n'avait pas
 * prévue : il n'y a pas de séance pour l'accueillir. Le calendrier renvoyait alors vers la liste
 * des activités, où la seule action visible était « Rattacher » — le coach ne pouvait pas
 * simplement <i>regarder</i> la sortie. Cette page montre la même chose que le « Réalisé » d'une
 * séance (chiffres, courbe, tours, zones, tracé) ; le rattachement reste possible, mais devient
 * un choix et non un passage obligé.</p>
 */
@Component({
  selector: 'app-activity-detail',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    DatePipe,
    RouterLink,
    IconComponent,
    SessionStatsComponent,
    ActivityChartComponent,
    ActivityLapsComponent,
    TimeInZoneBarComponent,
    ActivityRouteMapComponent,
    FeedbackRecapComponent,
  ],
  template: `
    @if (loading()) {
      <div class="card"><div class="skeleton" style="height: 120px;"></div></div>
    } @else if (!activity()) {
      <div class="card">Sortie introuvable.
        <a class="btn btn-ghost btn-sm" [routerLink]="['/app/athletes', athleteId(), 'activities']">Toutes les sorties</a>
      </div>
    } @else {
      @let a = activity()!;
      <div class="ad">
        <header class="ad-head">
          <button type="button" class="ad-back" (click)="back()">← Retour</button>
          <div class="ad-meta">
            @if (a.matchedWorkoutId) {
              <span class="badge badge-success">Rattachée à une séance</span>
            } @else {
              <span class="badge badge-neutral">Hors programme</span>
            }
            @if (category(); as c) { <span class="ad-sport">{{ c }}</span> }
            <span class="ad-date metric">{{ a.activityDate | date: 'EEE d MMM y' }} · {{ a.source }}</span>
          </div>
          <h1 class="display-sm">{{ a.title || 'Sortie' }}</h1>

          <div class="ad-actions">
            @if (a.matchedWorkoutId) {
              <a class="btn btn-ghost btn-sm" [routerLink]="['/app/athletes', athleteId(), 'workouts', a.matchedWorkoutId]">
                <app-icon name="calendar" [size]="15" /> Voir la séance
              </a>
            } @else {
              <!-- Rattacher reste possible, mais comme un choix : la sortie se lit sans. -->
              <button type="button" class="btn btn-ghost btn-sm" (click)="toggleMatch()">
                <app-icon name="link" [size]="15" /> Rattacher à une séance
              </button>
            }
          </div>
          @if (matchOpen()) {
            <div class="ad-match">
              @if (!candidatesLoaded()) {
                <span class="field-hint">Recherche des séances proches…</span>
              } @else if (!candidates().length) {
                <span class="field-hint">Aucune séance planifiée à ±3 jours de cette sortie. Elle reste lisible ici telle quelle.</span>
              } @else {
                <label class="field-hint" for="ad-match">Séance à laquelle la rattacher</label>
                <select id="ad-match" class="form-control" (change)="match($any($event.target).value)">
                  <option value="">Choisir une séance…</option>
                  @for (w of candidates(); track w.id) {
                    <option [value]="w.id">{{ w.scheduledDate | date: 'EEE d MMM' }} · {{ w.title }}</option>
                  }
                </select>
              }
            </div>
          }
        </header>

        <section class="card ad-block">
          <h2 class="ad-title">Réalisé</h2>
          <app-session-stats [realized]="realized()!" />
        </section>

        @if (hasFeedback()) {
          <section class="card ad-block">
            <h2 class="ad-title">Retour athlète</h2>
            <app-feedback-recap [feel]="a.feel" [rpe]="a.rpe" [fatigue]="a.fatigue" [pain]="a.pain"
                                [injuries]="a.injuries" [comment]="a.athleteComment" />
          </section>
        }

        <section class="card ad-block">
          <app-activity-chart [athleteId]="athleteId()" [activityId]="a.id" />
        </section>
        <section class="card ad-block">
          <app-activity-laps [athleteId]="athleteId()" [activityId]="a.id" />
        </section>
        <section class="card ad-block">
          <app-time-in-zone-bar [athleteId]="athleteId()" [activityId]="a.id" />
        </section>
        <section class="card ad-block">
          <app-activity-route-map [athleteId]="athleteId()" [activityId]="a.id" [height]="260" />
        </section>
      </div>
    }
  `,
  styles: [
    `
      .ad { max-width: 1040px; margin-inline: auto; display: flex; flex-direction: column; gap: var(--sp-4); }
      .ad-head { display: flex; flex-direction: column; gap: var(--sp-2); }
      .ad-head h1 { margin: var(--sp-1) 0 0; }
      .ad-back {
        width: fit-content; background: none; border: 0; padding: 0; cursor: pointer;
        color: var(--ink-3); font: inherit; font-size: var(--text-sm); font-weight: 600;
      }
      .ad-meta { display: flex; align-items: center; gap: var(--sp-2); flex-wrap: wrap; }
      .ad-sport { font-size: var(--text-sm); font-weight: 600; color: var(--ink-2); }
      .ad-date { font-size: var(--text-sm); color: var(--ink-3); }
      .ad-actions { display: flex; gap: var(--sp-2); flex-wrap: wrap; }
      .ad-match { display: flex; flex-direction: column; gap: var(--sp-1); max-width: 420px; }
      .ad-block { display: flex; flex-direction: column; gap: var(--sp-3); }
      .ad-title { margin: 0; font-size: var(--text-md, 1rem); }
    `,
  ],
})
export class ActivityDetailComponent {
  readonly athleteId = input.required<string>();
  readonly activityId = input.required<string>();

  private readonly activityService = inject(ActivityService);
  private readonly workoutService = inject(WorkoutService);
  private readonly toast = inject(ToastService);
  private readonly location = inject(Location);
  private readonly router = inject(Router);

  readonly loading = signal(true);
  readonly activity = signal<Activity | null>(null);
  readonly matchOpen = signal(false);
  readonly candidates = signal<Workout[]>([]);
  readonly candidatesLoaded = signal(false);

  readonly category = computed(() => {
    const a = this.activity();
    return a ? activityCategoryLabel(a) : '';
  });

  readonly realized = computed<RealizedStats | null>(() => {
    const a = this.activity();
    if (!a) return null;
    return {
      durationS: a.durationS,
      distanceM: a.distanceM,
      elevationGainM: a.elevationGainM,
      paceSPerKm: a.paceSPerKm,
      avgHr: a.avgHr,
      maxHr: a.maxHr,
      avgCadence: a.avgCadence,
      avgPowerW: a.avgPowerW,
      calories: a.calories,
    };
  });

  readonly hasFeedback = computed(() => {
    const a = this.activity();
    return !!a && (a.rpe != null || a.feel != null || a.fatigue != null || a.pain != null
      || !!a.athleteComment || (a.injuries?.length ?? 0) > 0);
  });

  constructor() {
    effect(() => {
      const athleteId = this.athleteId();
      const id = this.activityId();
      this.load(athleteId, id);
    });
  }

  private load(athleteId: string, id: string): void {
    this.loading.set(true);
    this.activityService.get(athleteId, id).subscribe({
      next: (a) => {
        this.activity.set(a);
        this.loading.set(false);
      },
      error: () => {
        this.activity.set(null);
        this.loading.set(false);
      },
    });
  }

  /** Retour d'où l'on vient (calendrier, liste) ; à défaut, la liste des sorties. */
  back(): void {
    if (window.history.length > 1) {
      this.location.back();
    } else {
      this.router.navigate(['/app/athletes', this.athleteId(), 'activities']);
    }
  }

  toggleMatch(): void {
    const a = this.activity();
    if (!a) return;
    if (this.matchOpen()) {
      this.matchOpen.set(false);
      return;
    }
    this.matchOpen.set(true);
    this.candidatesLoaded.set(false);
    this.workoutService
      .calendar(this.athleteId(), shiftDate(a.activityDate, -3), shiftDate(a.activityDate, 3))
      .subscribe({
        next: (ws) => {
          this.candidates.set(ws.filter((w) => w.status === 'PLANNED'));
          this.candidatesLoaded.set(true);
        },
        error: () => {
          this.candidates.set([]);
          this.candidatesLoaded.set(true);
        },
      });
  }

  match(workoutId: string): void {
    const a = this.activity();
    if (!a || !workoutId) return;
    this.activityService.match(this.athleteId(), a.id, workoutId).subscribe({
      next: (updated) => {
        this.toast.success('Sortie rattachée à la séance.');
        this.matchOpen.set(false);
        this.activity.set(updated);
      },
    });
  }
}

function shiftDate(iso: string, days: number): string {
  const d = new Date(iso);
  d.setDate(d.getDate() + days);
  return d.toISOString().slice(0, 10);
}
