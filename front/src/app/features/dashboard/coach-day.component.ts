import { DatePipe, LowerCasePipe } from '@angular/common';
import { SessionProfileComponent } from '../../shared/components/session-profile/session-profile.component';
import { SessionProfilePipe } from '../../shared/components/session-profile/session-profile.pipe';
import { blankSessionTitle } from '../../core/utils/blank-session-title';
import { FormsModule } from '@angular/forms';
import {
  ChangeDetectionStrategy,
  Component,
  OnInit,
  computed,
  inject,
  signal,
} from '@angular/core';
import { Router, RouterLink } from '@angular/router';
import { AthleteSummary } from '../../core/models/athlete.model';
import {
  WORKOUT_TYPE_LABELS,
  WorkoutType,
} from '../../core/models/workout.model';
import { WorkoutTemplate } from '../../core/models/workout-template.model';
import { CoachingRequestService } from '../../core/services/coaching-request.service';
import { AuthService } from '../../core/services/auth.service';
import { AthleteService } from '../../core/services/athlete.service';
import {
  CoachAlert,
  CoachDashboardService,
  CoachDaySession,
  FeedbackQueueItem,
  GettingStarted,
} from '../../core/services/coach-dashboard.service';
import {
  ConversationService,
  ConversationSummary,
} from '../../core/services/conversation.service';
import { NetworkStatusService } from '../../core/services/network-status.service';
import { ConfirmService } from '../../core/services/confirm.service';
import { CourseService } from '../../core/services/course.service';
import { ToastService } from '../../core/services/toast.service';
import { WorkoutService } from '../../core/services/workout.service';
import { WorkoutTemplateService } from '../../core/services/workout-template.service';
import { IconComponent } from '../../shared/components/icon/icon.component';
import { InstallPromptComponent } from '../../shared/components/install-prompt/install-prompt.component';
import { PushPromptComponent } from '../../shared/components/push-prompt/push-prompt.component';
import {
  ReplySheetComponent,
  type ReplyTarget,
} from '../../shared/components/reply-sheet/reply-sheet.component';
import { Proposal } from '../../core/models/decision.model';
import { DecisionService } from '../../core/services/decision.service';
import {
  CoachScope,
  CoachScopeService,
} from '../../core/services/coach-scope.service';
import { AlertGroup, groupAlerts } from '../../core/utils/alert-groups';
import { GettingStartedComponent } from './getting-started.component';
import { FeedbackQueueComponent } from './feedback-queue.component';
import { ProposalListComponent } from '../../shared/components/proposal-list/proposal-list.component';

type Scope = CoachScope;

/** Dernier chargement réussi : sert à dater ce que le cache affiche hors ligne. */
const STAMP_KEY = 'coach-day-loaded-at';

/**
 * « Ma journée » — l'écran du matin, pensé pour un téléphone.
 *
 * <p><b>Pourquoi il existe.</b> Ce qu'un coach cherche en ouvrant son application tient en une
 * phrase : <i>qui a mal, qui n'a pas fait sa séance, qui m'a écrit, qu'est-ce qui est prévu
 * aujourd'hui</i>. Ces quatre informations existaient toutes — alertes, file de retours,
 * conversations, calendrier — mais réparties sur quatre écrans, chacun avec ses filtres et sa
 * densité de bureau. Sur ordinateur, les parcourir coûte quelques clics ; sur un téléphone,
 * c'était le parcours entier, et c'est pourquoi personne ne le faisait.</p>
 *
 * <p><b>Ce qu'il n'est pas.</b> Ni un cockpit (le tableau de bord garde les KPI, la répartition
 * de forme et les courses), ni un calendrier. On ne conçoit pas une semaine ici : on regarde
 * une journée, et on agit dessus — ouvrir, déplacer, supprimer, planifier.</p>
 *
 * <p>Le périmètre par défaut est <b>mes athlètes</b>, pas tout le club : sur un écran de
 * téléphone, une file doit être la sienne pour valoir la peine d'être lue.</p>
 */
@Component({
  selector: 'app-coach-day',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    RouterLink,
    SessionProfileComponent,
    SessionProfilePipe,
    DatePipe,
    LowerCasePipe,
    FormsModule,
    IconComponent,
    InstallPromptComponent,
    PushPromptComponent,
    ReplySheetComponent,
    ProposalListComponent,
    FeedbackQueueComponent,
    GettingStartedComponent,
  ],
  templateUrl: './coach-day.component.html',
  styleUrl: './coach-day.component.scss',
})
export class CoachDayComponent implements OnInit {
  private readonly auth = inject(AuthService);
  private readonly dashboard = inject(CoachDashboardService);
  private readonly messages = inject(ConversationService);
  private readonly workouts = inject(WorkoutService);
  private readonly courses = inject(CourseService);
  private readonly templates = inject(WorkoutTemplateService);
  private readonly athletes = inject(AthleteService);
  private readonly confirm = inject(ConfirmService);
  private readonly toast = inject(ToastService);
  private readonly router = inject(Router);
  readonly network = inject(NetworkStatusService);
  private readonly decisions = inject(DecisionService);
  private readonly scopeStore = inject(CoachScopeService);

  readonly loading = signal(true);
  /** Le dernier chargement a échoué (réseau coupé, serveur muet) : on ne prétend pas que tout va bien. */
  readonly failed = signal(false);
  readonly alerts = signal<CoachAlert[]>([]);
  /** Taille de la file des retours, remontée par la file elle-même (null tant qu'inconnue). */
  readonly reviewCount = signal<number | null>(null);
  /** Étapes de démarrage d'un nouveau coach ; `null` dès qu'une séance porte une allure. */
  readonly guide = signal<GettingStarted | null>(null);
  /** Aucun athlète encore : l'écran ne montre que les étapes. */
  readonly newcomer = computed(() => {
    const g = this.guide();
    return g !== null && g.athleteId === null;
  });
  readonly conversations = signal<ConversationSummary[]>([]);
  readonly sessions = signal<CoachDaySession[]>([]);

  /**
   * Les propositions du produit — demandes d'athlètes et suggestions détectées. Elles se
   * referment en un tap, là où une alerte demande un jugement : d'où leur place, en tête.
   */
  readonly proposals = signal<Proposal[]>([]);

  /** Jour affiché par la section « La journée ». Les autres sections ne bougent pas avec lui. */
  readonly date = signal(todayIso());
  readonly isToday = computed(() => this.date() === todayIso());

  /**
   * Horodatage du dernier chargement réussi.
   *
   * <p>Le service worker sert la file depuis son cache quand le réseau ne répond pas en trois
   * secondes. C'est exactement ce qu'on veut dans le métro — à condition de le <b>dire</b> : une
   * liste d'alertes de sept heures du matin présentée comme l'état courant à midi vaut moins que
   * pas de liste du tout.</p>
   */
  readonly lastLoadedAt = signal<string | null>(readStamp());

  /** Périmètre partagé avec le tableau de bord et la pastille du menu. */
  readonly scope = this.scopeStore.scope;
  readonly scopeLabel = this.scopeStore.label;

  /** Fils avec des non-lus, les plus récents d'abord — le reste vit dans la boîte de réception. */
  readonly unread = computed(() =>
    this.conversations().filter((c) => c.unreadCount > 0),
  );

  /**
   * Ce qu'on montre de chaque file : les cinq premiers, jamais plus.
   *
   * <p>Sur le club de démonstration, la journée complète mesurait plus de vingt mille pixels de
   * haut — soixante-neuf cartes empilées. Une file qu'on ne finit jamais de faire défiler n'est
   * plus une file : c'est le cockpit qu'on cherchait précisément à ne pas refaire. Le compteur
   * de chaque section reste celui du <b>total</b>, et « Tout voir » mène à l'écran qui les porte
   * tous.</p>
   */
  private static readonly SHOWN = 5;
  readonly alertsExpanded = signal(false);
  /** Une ligne par athlète, dans l'ordre d'urgence du serveur. */
  readonly toSee = computed(() => groupAlerts(this.alerts()));
  readonly topToSee = computed(() =>
    this.alertsExpanded()
      ? this.toSee()
      : this.toSee().slice(0, CoachDayComponent.SHOWN),
  );
  otherReasons(g: AlertGroup): string {
    return [...new Set(g.others.map((o) => o.title.toLowerCase()))].join(', ');
  }
  readonly topUnread = computed(() =>
    this.unread().slice(0, CoachDayComponent.SHOWN),
  );
  readonly moreToSee = computed(() =>
    Math.max(0, this.toSee().length - this.topToSee().length),
  );
  readonly moreUnread = computed(() =>
    Math.max(0, this.unread().length - CoachDayComponent.SHOWN),
  );

  private readonly requests = inject(CoachingRequestService);
  /** Demandes de coaching à trancher : le même chiffre que la pastille du menu. */
  readonly awaitingRequests = this.requests.awaiting;

  ngOnInit(): void {
    this.load();
  }

  /** Athlète dont on cherche des créneaux de rattrapage — un seul à la fois. */
  readonly catchingUp = signal<string | null>(null);

  /**
   * Cherche où replacer les séances manquées de cet athlète.
   *
   * <p>Ne déplace rien : le serveur fabrique des propositions, qui viennent s'ajouter à la file
   * « à décider » juste au-dessus. Le coach garde la main sur chaque report — c'est son plan.</p>
   */
  catchUp(alert: CoachAlert): void {
    if (this.catchingUp()) return;
    this.catchingUp.set(alert.athleteId);
    this.decisions.catchUp(alert.athleteId).subscribe({
      next: (created) => {
        this.catchingUp.set(null);
        if (created.length === 0) {
          this.toast.info(
            'Aucun créneau libre cette semaine, ou la charge ne le permet pas.',
          );
          return;
        }
        this.toast.success(`${created.length} report(s) à valider.`);
        this.loadProposals();
      },
      error: () => {
        this.catchingUp.set(null);
        this.toast.error('Recherche impossible.');
      },
    });
  }

  /** Les propositions en attente sur le périmètre courant. */
  loadProposals(): void {
    this.decisions.proposals(this.scope()).subscribe({
      next: (p) => this.proposals.set(p),
      error: () => this.proposals.set([]),
    });
  }

  /**
   * Après une décision : on recharge tout, pas seulement la file.
   *
   * <p>Accepter une proposition modifie une séance — celle du jour, souvent — et parfois le
   * profil de l'athlète. Ne rafraîchir que la liste laisserait à l'écran une journée qui ne
   * correspond plus à ce qui vient d'être décidé.</p>
   */
  onProposalDecided(): void {
    this.load();
  }

  load(): void {
    this.loading.set(true);
    const scope = this.scope();
    // Les retours se chargent dans leur propre composant, sur le même périmètre. L'état de
    // l'écran (chargé, en échec, hors ligne) suit les alertes, qui viennent du même serveur.
    this.dashboard.alerts(scope).subscribe({
      next: (a) => {
        this.alerts.set(a);
        this.loading.set(false);
        this.failed.set(false);
        this.stampNow();
      },
      error: () => {
        this.alerts.set([]);
        this.loading.set(false);
        this.failed.set(true);
      },
    });
    this.messages.inbox().subscribe({
      next: (c) => this.conversations.set(c),
      error: () => this.conversations.set([]),
    });
    this.dashboard.get(scope).subscribe({
      next: (d) => this.guide.set(d.gettingStarted),
      error: () => this.guide.set(null),
    });
    this.requests.refreshAwaiting().subscribe({ error: () => undefined });
    this.loadProposals();
    this.loadDay();
  }

  /** Recharge la seule section « La journée » (changement de jour, action sur une séance). */
  loadDay(): void {
    this.dashboard.day(this.scope(), this.date()).subscribe({
      next: (s) => this.sessions.set(s),
      error: () => this.sessions.set([]),
    });
  }

  setScope(value: Scope): void {
    this.scopeStore.set(value);
    this.scopeOpen.set(false);
    this.alertsExpanded.set(false);
    this.load();
    // La pastille du menu suit le périmètre : elle doit dire le même chiffre que la file.
    this.dashboard.refreshPendingReviews().subscribe({ error: () => undefined });
  }

  readonly scopeOpen = signal(false);
  toggleScope(): void {
    this.scopeOpen.update((v) => !v);
  }
  readonly scopes = this.scopeStore.options;
  readonly scopeChoosable = this.scopeStore.choosable;

  shiftDay(days: number): void {
    const d = new Date(this.date() + 'T12:00:00');
    d.setDate(d.getDate() + days);
    this.date.set(isoOf(d));
    this.closeMenu();
    this.loadDay();
  }

  goToday(): void {
    this.date.set(todayIso());
    this.closeMenu();
    this.loadDay();
  }

  // --- Répondre sans quitter l'écran ----------------------------------------
  // « Répondre » menait au fil de l'athlète, donc hors de la file en cours de traitement : on
  // perdait sa place pour écrire une phrase. La feuille écrit dans le même fil, ici.

  readonly replyTo = signal<ReplyTarget | null>(null);

  replyToAlert(a: CoachAlert): void {
    this.closeMenu();
    this.replyTo.set({
      athleteId: a.athleteId,
      name: a.athleteName,
      about: a.title,
    });
  }

  replyToReview(it: FeedbackQueueItem): void {
    this.closeMenu();
    this.replyTo.set({
      athleteId: it.athleteId,
      name: it.athleteName,
      about: it.title,
    });
  }

  replyToSession(s: CoachDaySession): void {
    this.closeMenu();
    this.replyTo.set({
      athleteId: s.athleteId,
      name: s.athleteName,
      about: s.title,
    });
  }

  /** Un message envoyé peut avoir vidé un non-lu : la section Messages se recharge. */
  onReplySent(): void {
    this.messages.inbox().subscribe({
      next: (c) => this.conversations.set(c),
      error: () => undefined,
    });
  }

  // --- Actions rapides sur une séance ---------------------------------------
  // Ouvrir, modifier, déplacer, supprimer : les quatre gestes qu'un coach fait entre deux
  // séries au bord d'une piste. Tout le reste — construire la séance, la prescrire en
  // fourchettes — reste l'affaire de l'éditeur, sur un écran qui a la place de le faire.

  /** Séance dont le menu d'actions est ouvert (une seule à la fois). */
  readonly menuFor = signal<string | null>(null);
  /** Séance en cours de déplacement : la carte affiche alors son sélecteur de date. */
  readonly movingId = signal<string | null>(null);
  moveDate = '';

  toggleMenu(s: CoachDaySession): void {
    this.menuFor.update((id) => (id === s.workoutId ? null : s.workoutId));
    this.movingId.set(null);
  }

  closeMenu(): void {
    this.menuFor.set(null);
    this.movingId.set(null);
  }

  startMove(s: CoachDaySession): void {
    this.movingId.set(s.workoutId);
    this.moveDate = s.scheduledDate;
    this.menuFor.set(null);
  }

  confirmMove(s: CoachDaySession): void {
    const target = this.moveDate;
    if (!target || target === s.scheduledDate) {
      this.movingId.set(null);
      return;
    }
    this.workouts.reschedule(s.athleteId, s.workoutId, target).subscribe({
      next: () => {
        this.movingId.set(null);
        // La séance quitte le jour affiché : on la retire de la liste sans attendre le rechargement.
        this.sessions.update((l) =>
          l.filter((x) => x.workoutId !== s.workoutId),
        );
        this.toast.success(`${s.title} déplacée au ${frDate(target)}`);
      },
      error: () => this.toast.error('Déplacement impossible.'),
    });
  }

  open(s: CoachDaySession): void {
    this.router.navigate(
      ['/app/athletes', s.athleteId, 'workouts', s.workoutId],
      { queryParams: { from: 'journee' } },
    );
  }

  edit(s: CoachDaySession): void {
    this.router.navigate([
      '/app/athletes',
      s.athleteId,
      'workouts',
      s.workoutId,
      'structure',
    ]);
  }

  /**
   * Supprime une séance, après confirmation explicite. Pas d'annulation par pile ici : la
   * restauration fidèle d'une séance (attributs + prescription figée) vit dans le calendrier,
   * et la dupliquer à moitié serait pire que de demander une confirmation franche.
   */
  async remove(s: CoachDaySession): Promise<void> {
    this.closeMenu();
    const ok = await this.confirm.ask({
      title: 'Supprimer la séance ?',
      message:
        `« ${s.title} » du ${frDate(s.scheduledDate)}, chez ${s.athleteName}. ` +
        `Cette suppression est définitive.`,
      confirmLabel: 'Supprimer',
      danger: true,
    });
    if (!ok) return;
    this.workouts.delete(s.athleteId, s.workoutId).subscribe({
      next: () => {
        this.sessions.update((l) =>
          l.filter((x) => x.workoutId !== s.workoutId),
        );
        this.toast.success('Séance supprimée');
      },
      error: () => this.toast.error('Suppression impossible.'),
    });
  }

  // --- Planifier -------------------------------------------------------------

  readonly planOpen = signal(false);
  readonly planAthletes = signal<AthleteSummary[]>([]);
  readonly planTemplates = signal<WorkoutTemplate[]>([]);
  readonly planning = signal(false);
  planAthleteId = '';
  planDate = '';
  planQuery = '';

  /** Modèles filtrés par la recherche : une bibliothèque entière ne se parcourt pas au pouce. */
  readonly planMatches = computed(() => {
    const q = this.planFilter().trim().toLowerCase();
    const list = this.planTemplates();
    if (!q) return list.slice(0, 8);
    return list.filter((t) => t.name.toLowerCase().includes(q)).slice(0, 8);
  });
  private readonly planFilter = signal('');
  onPlanQuery(): void {
    this.planFilter.set(this.planQuery);
  }

  openPlan(): void {
    this.planOpen.set(true);
    this.planDate = this.date();
    this.closeMenu();
    if (!this.planAthletes().length) {
      this.athletes.list({ status: 'ACTIVE' }).subscribe({
        next: (p) => this.planAthletes.set(p.content),
        error: () => this.toast.error('Athlètes indisponibles.'),
      });
    }
    if (!this.planTemplates().length) {
      this.templates.listAll().subscribe({
        next: (t) => this.planTemplates.set(t),
        error: () => this.planTemplates.set([]),
      });
    }
  }

  closePlan(): void {
    this.planOpen.set(false);
    this.planQuery = '';
    this.planFilter.set('');
  }

  /** Planifie un modèle de la bibliothèque : mêmes cibles figées que depuis le calendrier. */
  planTemplate(t: WorkoutTemplate): void {
    if (!this.planAthleteId) {
      this.toast.warning('Choisis un athlète.');
      return;
    }
    this.planning.set(true);
    this.courses
      .schedule(this.planAthleteId, t.id, { date: this.planDate })
      .subscribe({
        next: () => {
          this.planning.set(false);
          this.closePlan();
          this.toast.success(`${t.name} planifiée le ${frDate(this.planDate)}`);
          if (this.planDate === this.date()) this.loadDay();
        },
        error: () => {
          this.planning.set(false);
          this.toast.error('Planification impossible.');
        },
      });
  }

  /**
   * Séance vierge : crée la séance puis ouvre l'éditeur de structure. C'est le seul geste de
   * cet écran qui mène à un écran de conception — on l'assume, il est explicite.
   */
  planBlank(): void {
    if (!this.planAthleteId) {
      this.toast.warning('Choisis un athlète.');
      return;
    }
    this.planning.set(true);
    const athleteId = this.planAthleteId;
    this.workouts
      .create(athleteId, {
        scheduledDate: this.planDate,
        type: 'ENDURANCE',
        title: blankSessionTitle(this.planDate),
        notes: null,
        steps: [],
      })
      .subscribe({
        next: (w) => {
          this.planning.set(false);
          this.closePlan();
          this.router.navigate([
            '/app/athletes',
            athleteId,
            'workouts',
            w.id,
            'structure',
          ]);
        },
        error: () => {
          this.planning.set(false);
          this.toast.error('Création impossible.');
        },
      });
  }

  // --- La journée : filtres et regroupement -----------------------------------

  readonly dayFilters = [
    { id: 'all', label: 'Tout' },
    { id: 'todo', label: 'À faire' },
    { id: 'done', label: 'Faites' },
    { id: 'missed', label: 'Manquées' },
    { id: 'review', label: 'Retour en attente' },
  ] as const;
  readonly dayFilter = signal<'all' | 'todo' | 'done' | 'missed' | 'review'>('all');

  private matches(s: CoachDaySession, f: string): boolean {
    switch (f) {
      case 'todo': return s.status === 'PLANNED';
      case 'done': return s.status === 'COMPLETED' || s.status === 'PARTIAL';
      case 'missed': return s.status === 'MISSED';
      case 'review': return s.awaitingReview;
      default: return true;
    }
  }

  filterCount(f: string): number {
    return this.sessions().filter((s) => this.matches(s, f)).length;
  }

  /** Séances du jour filtrées, regroupées par intitulé — un groupe qui court la même séance tient en un bloc. */
  readonly dayGroups = computed(() => {
    const f = this.dayFilter();
    const groups = new Map<string, { title: string; type: string | null; items: CoachDaySession[] }>();
    for (const s of this.sessions()) {
      if (!this.matches(s, f)) continue;
      const g = groups.get(s.title) ?? { title: s.title, type: s.type, items: [] };
      g.items.push(s);
      groups.set(s.title, g);
    }
    return [...groups.values()].sort((a, b) => b.items.length - a.items.length || a.title.localeCompare(b.title));
  });

  // --- Affichage -------------------------------------------------------------

  typeLabel(type: string | null): string {
    return type ? (WORKOUT_TYPE_LABELS[type as WorkoutType] ?? type) : '';
  }

  statusLabel(status: CoachDaySession['status']): string {
    return {
      PLANNED: 'Prévu',
      COMPLETED: 'Réalisé',
      PARTIAL: 'Partiel',
      MISSED: 'Manqué',
    }[status];
  }

  /** Extrait d'un commentaire : la ligne reste lisible, le détail est derrière le lien. */
  excerpt(text: string | null, max = 110): string {
    if (!text) return '';
    return text.length > max ? text.slice(0, max).trimEnd() + '…' : text;
  }

  /** Initiales d'un fil : le titre peut être un nom, un groupe ou le club. */
  initials(title: string): string {
    return title
      .split(/\s+/)
      .filter(Boolean)
      .slice(0, 2)
      .map((w) => w[0])
      .join('')
      .toUpperCase();
  }

  /**
   * « Rien de prévu » n'est pas une erreur : c'est une information, et souvent une bonne. Encore
   * faut-il l'avoir vérifié — un chargement en échec n'autorise pas à annoncer une journée calme.
   */
  readonly quiet = computed(
    () =>
      !this.loading() &&
      !this.failed() &&
      !this.alerts().length &&
      !this.reviewCount() &&
      !this.awaitingRequests() &&
      !this.unread().length,
  );

  private stampNow(): void {
    const iso = new Date().toISOString();
    this.lastLoadedAt.set(iso);
    try {
      localStorage.setItem(STAMP_KEY, iso);
    } catch {
      /* horodatage non persisté */
    }
  }

  /** « aujourd'hui à 7 h 12 », « hier à 21 h 04 », ou la date pleine au-delà. */
  freshness(): string {
    const iso = this.lastLoadedAt();
    if (!iso) return '';
    const d = new Date(iso);
    const heure = d.toLocaleTimeString('fr-FR', {
      hour: '2-digit',
      minute: '2-digit',
    });
    const jour = isoOf(d);
    if (jour === todayIso()) return `aujourd'hui à ${heure}`;
    const hier = new Date();
    hier.setDate(hier.getDate() - 1);
    if (jour === isoOf(hier)) return `hier à ${heure}`;
    return `${d.toLocaleDateString('fr-FR', { day: 'numeric', month: 'short' })} à ${heure}`;
  }
}

function readStamp(): string | null {
  try {
    return localStorage.getItem(STAMP_KEY);
  } catch {
    return null;
  }
}

function todayIso(): string {
  return isoOf(new Date());
}

function isoOf(d: Date): string {
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;
}

function frDate(iso: string): string {
  return new Date(iso + 'T12:00:00').toLocaleDateString('fr-FR', {
    weekday: 'short',
    day: 'numeric',
    month: 'short',
  });
}
