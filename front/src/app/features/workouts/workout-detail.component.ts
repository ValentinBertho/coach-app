import {
  ChangeDetectionStrategy,
  Component,
  OnInit,
  computed,
  inject,
  input,
  signal,
} from '@angular/core';
import { IconComponent } from '../../shared/components/icon/icon.component';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import {
  STATUS_BADGE,
  STATUS_LABELS,
  STEP_TYPE_LABELS,
  WORKOUT_TYPE_LABELS,
  Workout,
  WorkoutStatus,
} from '../../core/models/workout.model';
import { WorkoutService } from '../../core/services/workout.service';
import { DatePipe, DecimalPipe } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { ToastService } from '../../core/services/toast.service';
import { ConfirmService } from '../../core/services/confirm.service';
import { SaveToLibraryService } from '../../core/services/save-to-library.service';
import {
  DataOriginTagComponent,
  IntensityZoneBadgeComponent,
  type IntensityZone as ZoneNum,
} from '../../shared/components/physiology';
import { StickyActionBarComponent } from '../../shared/components/ui';
import {
  CalculatedBlockEntry,
  WorkoutPrescription,
} from '../../core/models/course.model';
import { CoursePrescriptionViewComponent } from '../../shared/components/course-prescription-view/course-prescription-view.component';
import { TrainingZone } from '../../core/models/training-zone.model';
import { TrainingZoneService } from '../../core/services/training-zone.service';
import { Activity } from '../../core/models/activity.model';
import { ActivityService } from '../../core/services/activity.service';
import { PaceReferenceService } from '../../core/services/pace-reference.service';
import { ComplianceVerdictComponent } from '../../shared/components/compliance-verdict/compliance-verdict.component';
import { Compliance } from '../../core/models/decision.model';
import { DecisionService } from '../../core/services/decision.service';
import { plannedVolume } from '../../core/utils/planned-volume';
import { formatBlockVolume } from '../../core/utils/prescription-format';
import { ActivityChartComponent } from '../../shared/components/activity-chart/activity-chart.component';
import { ActivityLapsComponent } from '../../shared/components/activity-laps/activity-laps.component';
import { ActivityRouteMapComponent } from '../../shared/components/activity-route-map/activity-route-map.component';
import { FeedbackRecapComponent } from '../../shared/components/feedback-recap/feedback-recap.component';
import {
  PlannedStats,
  RealizedStats,
  SessionStatsComponent,
} from '../../shared/components/session-stats/session-stats.component';
import { SessionThreadComponent } from '../../shared/components/session-thread/session-thread.component';
import { Message } from '../../core/models/message.model';
import { MessageService } from '../../core/services/message.service';
import { TermHelpComponent } from '../../shared/components/term-help/term-help.component';

/** Segment de la barre de répartition du temps par zone (façon Nolio). */
interface ZoneSegment {
  name: string;
  color: string;
  durationS: number;
  pct: number;
}

type State = 'loading' | 'ready' | 'error';

/**
 * Page séance (lecture) — vue coach. Registres distincts : prescription /
 * explication / retour athlète. Réutilise les primitives (zones, origine).
 * L'édition est une action délibérée (lien vers l'éditeur), conforme à la
 * distinction lecture vs édition du blueprint §7.3.
 */
@Component({
  selector: 'app-workout-detail',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [TermHelpComponent, DecimalPipe, 
    IconComponent,
    RouterLink,
    FormsModule,
    DatePipe,
    IntensityZoneBadgeComponent,
    DataOriginTagComponent,
    StickyActionBarComponent,
    CoursePrescriptionViewComponent,
    SessionStatsComponent,
    ActivityChartComponent,
    ActivityLapsComponent,
    ActivityRouteMapComponent,
    FeedbackRecapComponent,
    ComplianceVerdictComponent,
    SessionThreadComponent,
  ],
  templateUrl: './workout-detail.component.html',
  styleUrl: './workout-detail.component.scss',
})
export class WorkoutDetailComponent implements OnInit {
  private readonly workoutService = inject(WorkoutService);
  private readonly zoneService = inject(TrainingZoneService);
  private readonly activityService = inject(ActivityService);
  private readonly paceReference = inject(PaceReferenceService);
  private readonly toast = inject(ToastService);
  private readonly messages = inject(MessageService);
  private readonly decisions = inject(DecisionService);

  /** Allure d'endurance de l'athlète, seule base admise pour estimer un volume écrit en durée. */
  readonly referencePace = signal<number | null>(null);
  private readonly confirm = inject(ConfirmService);
  private readonly library = inject(SaveToLibraryService);
  private readonly router = inject(Router);
  /**
   * Arrivé depuis « Ma journée » (une séance du jour, un retour à traiter) : le retour y ramène.
   * Il menait toujours au programme, et le coach perdait sa file à chaque séance ouverte.
   */
  readonly fromDay = inject(ActivatedRoute).snapshot.queryParamMap.get('from') === 'journee';

  /** Activité réalisée rapprochée de la séance (vue « réalisé » façon Nolio). */
  readonly activity = signal<Activity | null>(null);

  /**
   * « Séance tenue ? ». Nulle tant qu'il n'y a rien à confronter — pas de sortie rattachée, ou
   * pas de fourchette prescrite. Le composant se tait alors, plutôt que d'afficher un zéro qui
   * accuserait l'athlète d'une absence de données.
   */
  readonly compliance = signal<Compliance | null>(null);

  /** Chiffres mesurés de la sortie rapprochée, tels que le bandeau partagé les attend. */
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

  /**
   * Cibles prescrites, à confronter au réalisé. Les totaux calculés de la structure priment sur
   * les cibles globales saisies à la main : c'est la prescription réellement construite bloc par
   * bloc, celle que l'athlète a suivie.
   */
  readonly plannedStats = computed<PlannedStats | null>(() => {
    const w = this.workout();
    if (!w) return null;
    const calc = this.courseRx()?.calculated;
    const durationS = calc?.totalDurationS ?? w.targetDurationS ?? null;
    // Une séance écrite en durée, sans allure prescrite, n'a pas de distance calculable : le
    // total ne comptait alors que les blocs chiffrables et pouvait annoncer « 0,1 km » pour une
    // heure de course. Un ordre de grandeur tiré de l'allure d'endurance de l'athlète, marqué
    // comme tel, vaut mieux qu'un chiffre faux — et la séance, elle, n'est pas modifiée.
    const volume = plannedVolume(
      calc?.totalDistanceM ?? w.targetDistanceM ?? null,
      durationS,
      this.referencePace(),
    );
    return {
      durationS,
      distanceM: volume?.distanceM ?? null,
      distanceIndicative: volume?.indicative ?? false,
    };
  });

  /** Zones du club (id → nom/couleur), pour la répartition du temps par zone. */
  readonly zones = signal<TrainingZone[]>([]);
  /**
   * Verse cette séance dans la bibliothèque, depuis sa fiche.
   *
   * <p>On décide de garder une séance à deux moments : en la posant sur le calendrier, et en la
   * relisant. Le geste existait au premier, pas au second — il fallait repasser par « Adapter »
   * pour trouver le bouton, alors qu'on vient justement de constater ici que la séance mérite
   * d'être resservie.</p>
   */
  async saveToLibrary(): Promise<void> {
    const w = this.workout();
    if (!w) return;
    await this.library.promptAndSave({
      id: w.id,
      athleteId: this.athleteId(),
      title: w.title,
    });
  }

  private readonly zoneById = computed(() => {
    const map = new Map<string, TrainingZone>();
    for (const z of this.zones()) map.set(z.id, z);
    return map;
  });

  /** Répartition du temps planifié par zone (barre + légende façon Nolio). */
  readonly zoneDistribution = computed<{
    segments: ZoneSegment[];
    totalS: number;
  }>(() => {
    const calc = this.courseRx()?.calculated;
    if (!calc) return { segments: [], totalS: 0 };
    const byZone = new Map<string, number>();
    const add = (
      zoneId: string | null | undefined,
      s: number | null | undefined,
    ) => {
      if (!zoneId || !s) return;
      byZone.set(zoneId, (byZone.get(zoneId) ?? 0) + s);
    };
    const acc = (entries: CalculatedBlockEntry[]) => {
      for (const e of entries) {
        add(e.block.prescription?.zoneId, e.calc?.estimatedDurationS);
        // Une récupération par répétition, la dernière comprise, et autant de fois qu'il y a de
        // séries ; entre deux séries, la récup de série remplace celle de la répétition. Compter
        // (reps - 1) laissait la dernière descente hors de la répartition par zone.
        const sets =
          e.block.sets && e.block.sets > 1 ? Math.floor(e.block.sets) : 1;
        const setRecoveries =
          sets > 1 && e.block.setRecovery?.durationS ? sets - 1 : 0;
        const reps =
          (e.block.reps && e.block.reps > 1 ? e.block.reps : 1) * sets -
          setRecoveries;
        if (reps > 0 && e.recoveryCalc?.estimatedDurationS) {
          add(
            e.block.recovery?.prescription?.zoneId,
            e.recoveryCalc.estimatedDurationS * reps,
          );
        }
        if (setRecoveries) {
          add(
            e.block.setRecovery?.prescription?.zoneId,
            e.block.setRecovery!.durationS! * setRecoveries,
          );
        }
        // Un enchaînement n'a ni zone ni durée à son niveau : sans cette boucle, « 8 × (200 /
        // 400) » — le corps même de la séance — disparaissait de la répartition, qui n'aurait
        // plus montré que l'échauffement et le retour au calme.
        const repeats =
          (e.block.reps && e.block.reps > 1 ? e.block.reps : 1) * sets;
        const steps = e.steps ?? [];
        for (const [i, se] of steps.entries()) {
          add(
            se.step.prescription?.zoneId,
            (se.calc?.estimatedDurationS ?? 0) * repeats,
          );
          const isLast = i === steps.length - 1;
          const times = repeats - (isLast ? setRecoveries : 0);
          if (times > 0 && se.recoveryCalc?.estimatedDurationS) {
            add(
              se.step.recovery?.prescription?.zoneId,
              se.recoveryCalc.estimatedDurationS * times,
            );
          }
        }
      }
    };
    acc(calc.warmup);
    acc(calc.main);
    acc(calc.cooldown);
    const totalS = [...byZone.values()].reduce((s, v) => s + v, 0);
    if (!totalS) return { segments: [], totalS: 0 };
    const segments = [...byZone.entries()]
      .map(([zoneId, durationS]) => {
        const z = this.zoneById().get(zoneId);
        return {
          name: z?.name ?? 'Zone',
          color: z?.color || 'var(--ink-3)',
          durationS,
          pct: (durationS / totalS) * 100,
        };
      })
      .sort((a, b) => b.durationS - a.durationS);
    return { segments, totalS };
  });

  readonly athleteId = input.required<string>();
  readonly workoutId = input.required<string>();

  readonly typeLabels = WORKOUT_TYPE_LABELS;
  readonly stepLabels = STEP_TYPE_LABELS;
  readonly statusLabels = STATUS_LABELS;
  readonly statusBadge = STATUS_BADGE;

  readonly state = signal<State>('loading');
  readonly workout = signal<Workout | null>(null);
  /** Prescription course en fourchettes (snapshot + cibles calculées) — affichage prioritaire. */
  readonly courseRx = signal<WorkoutPrescription | null>(null);
  readonly courseRxHasContent = computed(() => {
    // Illisible : la carte reste, c'est elle qui porte l'avertissement.
    if (this.courseRx()?.unreadable) return true;
    const c = this.courseRx()?.calculated;
    return !!c && c.warmup.length + c.main.length + c.cooldown.length > 0;
  });

  /**
   * La séance a-t-elle un retour athlète déclaré ? Un seul champ suffit : un athlète qui n'a tapé
   * qu'un visage s'est prononcé, et afficher « aucun retour » effacerait son geste.
   */
  readonly hasFeedback = computed(() => {
    const w = this.workout();
    if (!w) return false;
    return (
      w.feel != null ||
      w.rpe != null ||
      w.fatigue != null ||
      w.pain != null ||
      !!w.athleteComment ||
      (w.injuries?.length ?? 0) > 0
    );
  });

  /**
   * RPE prescrit de la séance : moyenne des RPE de bloc pondérée par leur durée estimée. La
   * boucle prescription → ressenti existait des deux côtés mais n'était confrontée nulle part ;
   * pondérer par la durée évite qu'un bloc de 2 min pèse autant qu'un bloc de 40 min.
   */
  readonly prescribedRpe = computed<number | null>(() => {
    const calc = this.courseRx()?.calculated;
    if (!calc) return null;
    let weighted = 0;
    let totalS = 0;
    for (const e of [...calc.warmup, ...calc.main, ...calc.cooldown]) {
      // Un enchaînement porte ses RPE sur ses allures, pas sur lui-même : les ignorer revenait
      // à juger la séance sur son seul échauffement.
      for (const se of e.steps ?? []) {
        if (se.step.rpe == null) continue;
        const s =
          (se.calc?.estimatedDurationS ?? 60) *
          ((e.block.reps ?? 1) * (e.block.sets ?? 1));
        weighted += se.step.rpe * s;
        totalS += s;
      }
      const rpe = e.block.rpe;
      if (rpe == null) continue;
      // Un bloc sans durée estimée compte quand même, avec un poids neutre d'une minute.
      const s = e.calc?.estimatedDurationS ?? 60;
      weighted += rpe * s;
      totalS += s;
    }
    if (!totalS) return null;
    return Math.round((weighted / totalS) * 10) / 10;
  });

  /** Écart entre RPE ressenti et RPE prescrit (positif = plus dur que prévu). */
  readonly rpeGap = computed<number | null>(() => {
    const felt = this.workout()?.rpe;
    const planned = this.prescribedRpe();
    if (felt == null || planned == null) return null;
    return Math.round((felt - planned) * 10) / 10;
  });

  /** Au-delà de ±2, l'écart mérite l'attention du coach (séance mal calibrée ou athlète en difficulté). */
  readonly rpeGapNotable = computed(() => Math.abs(this.rpeGap() ?? 0) >= 2);

  // --- Fil de la séance : commentaire du coach, puis l'échange qui s'ensuit ---------------
  /** Messages de la messagerie rattachés à cette séance (la suite du commentaire). */
  readonly thread = signal<Message[]>([]);
  readonly sendingReply = signal(false);

  /**
   * Répond à l'athlète depuis la séance.
   *
   * <p>Écrit dans le fil de messagerie, rattaché à cette séance : c'est le même canal que la
   * boîte de réception, vu par le bout qui porte le contexte. Répondre vaut lecture — le
   * serveur referme l'attente ouverte par la réponse de l'athlète, et la séance quitte l'alerte
   * du cockpit sans geste supplémentaire.</p>
   */
  sendReply(body: string): void {
    const text = body.trim();
    if (!text || this.sendingReply()) return;
    this.sendingReply.set(true);
    this.messages
      .coachSend(this.athleteId(), text, this.workoutId())
      .subscribe({
        next: (m) => {
          this.sendingReply.set(false);
          this.thread.update((l) => [...l, m]);
          this.workout.update((w) =>
            w ? { ...w, athleteReplyReadAt: new Date().toISOString() } : w,
          );
          this.toast.success('Réponse envoyée à l’athlète.');
        },
        error: () => {
          this.sendingReply.set(false);
          this.toast.error('Envoi impossible.');
        },
      });
  }

  // --- Commentaire du coach sur la séance réalisée --------------------------
  coachCommentDraft = '';
  readonly savingComment = signal(false);
  readonly editingComment = signal(false);

  startEditComment(): void {
    this.coachCommentDraft = this.workout()?.coachComment ?? '';
    this.editingComment.set(true);
  }
  cancelEditComment(): void {
    this.editingComment.set(false);
  }

  saveCoachComment(): void {
    if (this.savingComment()) return;
    this.savingComment.set(true);
    const text = this.coachCommentDraft.trim();
    this.workoutService
      .setCoachComment(this.athleteId(), this.workoutId(), text || null)
      .subscribe({
        next: (updated) => {
          this.workout.set(updated);
          this.savingComment.set(false);
          this.editingComment.set(false);
          this.toast.success(
            text ? 'Commentaire envoyé à l’athlète' : 'Commentaire retiré.',
          );
        },
        error: () => {
          this.savingComment.set(false);
          this.toast.error('Enregistrement impossible.');
        },
      });
  }

  /** Bandeau de stats façon Nolio : durée · distance · allure moyenne · charge estimée. */
  readonly sessionStats = computed(() => {
    const w = this.workout();
    if (!w) return null;
    const calc = this.courseRx()?.calculated;
    const durationS = calc?.totalDurationS ?? w.targetDurationS ?? null;
    const distanceM = calc?.totalDistanceM ?? w.targetDistanceM ?? null;
    const paceLabel =
      durationS && distanceM
        ? this.fmtPace(durationS / (distanceM / 1000))
        : null;
    const loadUA =
      w.rpe != null && durationS ? Math.round(w.rpe * (durationS / 60)) : null;
    return {
      durationLabel: durationS ? this.fmtDuration(durationS) : null,
      distanceKm: distanceM ? distanceM / 1000 : null,
      paceLabel,
      loadUA,
    };
  });

  fmtDuration(totalS: number): string {
    const min = Math.round(totalS / 60);
    if (min < 60) return `${min} min`;
    return `${Math.floor(min / 60)}h${String(min % 60).padStart(2, '0')}`;
  }

  fmtPace(secPerKm: number): string {
    const m = Math.floor(secPerKm / 60);
    const s = Math.round(secPerKm % 60);
    return `${m}:${s.toString().padStart(2, '0')}`;
  }

  ngOnInit(): void {
    this.load();
  }

  load(): void {
    this.state.set('loading');
    this.courseRx.set(null);
    this.activity.set(null);
    this.workoutService.get(this.athleteId(), this.workoutId()).subscribe({
      next: (w) => {
        this.workout.set(w);
        this.state.set('ready');
      },
      error: () => this.state.set('error'),
    });
    this.workoutService
      .prescription(this.athleteId(), this.workoutId())
      .subscribe({
        next: (p) => this.courseRx.set(p),
        error: () => this.courseRx.set(null),
      });
    // Les zones lues sont celles de l'échelle appliquée à CET athlète (modèle de zones).
    this.zoneService
      .list({ athleteId: this.athleteId() })
      .subscribe({
        next: (z) => this.zones.set(z),
        error: () => this.zones.set([]),
      });
    this.decisions.compliance(this.athleteId(), this.workoutId()).subscribe({
      next: (c) => this.compliance.set(c),
      error: () => this.compliance.set(null),
    });
    this.activityService
      .forWorkout(this.athleteId(), this.workoutId())
      .subscribe({
        next: (a) => this.activity.set(a),
        error: () => this.activity.set(null),
      });
    this.paceReference.forAthlete(this.athleteId()).subscribe({
      next: (p) => this.referencePace.set(p),
      error: () => this.referencePace.set(null),
    });
    // Le fil de la séance, et son accusé de lecture. Ouvrir la fiche vaut lecture : c'est ici
    // que la réponse se lit, donc c'est ici que l'attente se referme — sinon l'alerte du cockpit
    // resterait allumée derrière un coach qui a pourtant tout vu.
    this.messages
      .coachWorkoutThread(this.athleteId(), this.workoutId())
      .subscribe({
        next: (t) => {
          this.thread.set(t);
          // Seulement s'il y a quelque chose à lire : appeler l'accusé de lecture à chaque
          // ouverture de fiche coûterait une requête d'écriture sur toutes les séances du club.
          if (t.some((m) => m.senderRole === 'ATHLETE')) this.markReplyRead();
        },
        error: () => this.thread.set([]),
      });
  }

  /** Silencieux : ne pas avoir marqué une réponse comme lue n'interrompt personne. */
  private markReplyRead(): void {
    this.workoutService
      .markReplyRead(this.athleteId(), this.workoutId())
      .subscribe({ error: () => undefined });
  }

  /** Écart de durée signé (« +2:15 » / « -0:40 ») pour l'affichage prévu/réalisé. */
  fmtDeltaDuration(deltaS: number): string {
    const sign = deltaS >= 0 ? '+' : '−';
    const abs = Math.abs(deltaS);
    const m = Math.floor(abs / 60);
    const s = abs % 60;
    return `${sign}${m}:${s.toString().padStart(2, '0')}`;
  }

  setStatus(status: WorkoutStatus): void {
    this.workoutService
      .updateStatus(this.athleteId(), this.workoutId(), status)
      .subscribe({
        next: (w) => {
          this.workout.set(w);
          this.toast.success(
            `Séance ${this.statusLabels[status].toLowerCase()}.`,
          );
        },
        error: () => this.toast.error('Mise à jour impossible.'),
      });
  }

  async remove(): Promise<void> {
    const ok = await this.confirm.ask({
      title: 'Supprimer cette séance ?',
      message: 'Cette action est définitive.',
      confirmLabel: 'Supprimer',
      danger: true,
    });
    if (!ok) return;
    this.workoutService.delete(this.athleteId(), this.workoutId()).subscribe({
      next: () => {
        this.toast.success('Séance supprimée.');
        this.router.navigate(['/app/athletes', this.athleteId()]);
      },
      error: () => this.toast.error('Suppression impossible.'),
    });
  }

  zoneNum(zone: string | null): ZoneNum | null {
    if (!zone) return null;
    const n = Number(zone.replace(/\D/g, ''));
    return n >= 1 && n <= 5 ? (n as ZoneNum) : null;
  }

  /** Cible d'un pas course — écriture partagée par tous les écrans (cf. prescription-format). */
  stepTarget(distanceM: number | null, durationS: number | null): string {
    return formatBlockVolume(distanceM, durationS);
  }
}
