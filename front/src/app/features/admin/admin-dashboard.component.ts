import { DatePipe, DecimalPipe } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  OnInit,
  computed,
  inject,
  signal,
  WritableSignal,
} from '@angular/core';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { Observable } from 'rxjs';
import {
  ActivationFunnel,
  AdminOverview,
  AdminSignal,
  CoachAtRisk,
  CoachRiskReason,
  CockpitFeedItem,
  CockpitFeedKind,
  CockpitHealth,
  CockpitKpi,
  CockpitKpis,
} from '../../core/models/admin.model';
import { AdminService } from '../../core/services/admin.service';
import { ToastService } from '../../core/services/toast.service';
import { IconComponent } from '../../shared/components/icon/icon.component';
import { SkeletonComponent } from '../../shared/components/skeleton/skeleton.component';

/** État d'un bloc chargé à part : chacun s'affiche, attend ou échoue sans gêner les autres. */
interface Block<T> {
  loading: boolean;
  failed: boolean;
  data: T | null;
}

const idle = <T>(): Block<T> => ({ loading: true, failed: false, data: null });

/** Une tuile d'indicateur prête à dessiner : textes calculés, courbe en coordonnées SVG. */
export interface KpiTile {
  key: CockpitKpi['key'];
  label: string;
  hint: string;
  value: string;
  delta: string | null;
  trend: 'up' | 'down' | 'flat' | null;
  target: string | null;
  targetRaw: number | null;
  /** Atteinte de la cible : vert si atteinte, orange sous 80 %, sinon neutre. */
  targetState: 'met' | 'near' | 'far' | null;
  unit: CockpitKpi['unit'];
  detail: string | null;
  link: string | null;
  spark: Sparkline | null;
}

export interface Sparkline {
  line: string;
  area: string;
  /** Dernier point complet (plein) et semaine en cours (creux). */
  dots: { x: number; y: number; partial: boolean }[];
  targetY: number | null;
  first: string;
  last: string;
}

export const SPARK_W = 220;
export const SPARK_H = 48;
const PAD = 4;

/** Valeur lisible : nombre entier ou pourcentage, « — » quand il n'y a rien à mesurer. */
export function formatKpi(value: number | null | undefined, unit: string): string {
  if (value == null || !Number.isFinite(value)) return '—';
  if (unit === 'percent') return `${Math.round(value * 100)}\u202f%`;
  return Math.round(value).toLocaleString('fr-FR');
}

/**
 * Courbe des 12 semaines. Les semaines sans valeur (aucune séance prévue, par exemple) coupent
 * le tracé plutôt que de tomber à zéro : un trou n'est pas une chute.
 */
export function sparkline(kpi: CockpitKpi): Sparkline | null {
  const points = Array.isArray(kpi.points) ? kpi.points : [];
  if (points.length < 2) return null;
  const values = points.map((p) => (typeof p?.value === 'number' && Number.isFinite(p.value) ? p.value : null));
  const known = values.filter((v): v is number => v != null);
  if (!known.length) return null;
  const target = typeof kpi.target === 'number' && Number.isFinite(kpi.target) ? kpi.target : null;
  const max = Math.max(...known, target ?? 0, kpi.unit === 'percent' ? 0.0001 : 1);
  const x = (i: number) => PAD + (i * (SPARK_W - 2 * PAD)) / (points.length - 1);
  const y = (v: number) => SPARK_H - PAD - (v / max) * (SPARK_H - 2 * PAD);

  let line = '';
  let pen = false;
  values.forEach((v, i) => {
    if (v == null) {
      pen = false;
      return;
    }
    line += `${pen ? 'L' : 'M'}${x(i).toFixed(1)},${y(v).toFixed(1)} `;
    pen = true;
  });
  const firstIdx = values.findIndex((v) => v != null);
  const lastIdx = values.length - 1 - [...values].reverse().findIndex((v) => v != null);
  const area =
    `M${x(firstIdx).toFixed(1)},${SPARK_H - PAD} ` +
    values
      .map((v, i) => (v == null ? '' : `L${x(i).toFixed(1)},${y(v).toFixed(1)} `))
      .join('') +
    `L${x(lastIdx).toFixed(1)},${SPARK_H - PAD} Z`;
  const dots = values
    .map((v, i) => ({ v, i }))
    .filter(({ v, i }) => v != null && i >= values.length - 2)
    .map(({ v, i }) => ({ x: x(i), y: y(v as number), partial: !!points[i]?.partial }));
  const label = (d: string | undefined) => {
    if (!d) return '';
    const date = new Date(`${d}T00:00:00`);
    return Number.isNaN(date.getTime())
      ? ''
      : date.toLocaleDateString('fr-FR', { day: 'numeric', month: 'short' });
  };
  return {
    line: line.trim(),
    area,
    dots,
    targetY: target != null ? y(target) : null,
    first: label(points[0]?.weekStart),
    last: 'cette sem.',
  };
}

/** Une tuile à partir de ce que renvoie le serveur, sans jamais lever d'exception. */
export function toTile(kpi: CockpitKpi): KpiTile {
  const unit = kpi.unit === 'percent' ? 'percent' : 'count';
  const value = typeof kpi.value === 'number' ? kpi.value : null;
  const previous = typeof kpi.previous === 'number' ? kpi.previous : null;
  const target = typeof kpi.target === 'number' ? kpi.target : null;

  let delta: string | null = null;
  let trend: KpiTile['trend'] = null;
  if (value != null && previous != null) {
    const diff = value - previous;
    trend = Math.abs(diff) < 1e-9 ? 'flat' : diff > 0 ? 'up' : 'down';
    const shown =
      unit === 'percent'
        ? `${Math.round(Math.abs(diff) * 100)} pt`
        : Math.round(Math.abs(diff)).toLocaleString('fr-FR');
    delta = trend === 'flat' ? 'stable' : `${diff > 0 ? '+' : '−'}${shown}`;
  }
  let targetState: KpiTile['targetState'] = null;
  if (target != null && target > 0 && value != null) {
    targetState = value >= target ? 'met' : value >= target * 0.8 ? 'near' : 'far';
  }
  let spark: Sparkline | null = null;
  try {
    spark = sparkline(kpi);
  } catch {
    spark = null;
  }
  return {
    key: kpi.key,
    label: kpi.label ?? kpi.key,
    hint: kpi.hint ?? '',
    value: formatKpi(value, unit),
    delta,
    trend,
    target: target != null ? formatKpi(target, unit) : null,
    targetRaw: target,
    targetState,
    unit,
    detail: kpi.detail ?? null,
    link: kpi.link ?? null,
    spark,
  };
}

const FEED_ICONS: Record<CockpitFeedKind, string> = {
  SIGNUP_COACH: 'user',
  SIGNUP_ATHLETE: 'footprints',
  CLUB: 'building-2',
  ATHLETE: 'users',
  WATCH: 'watch',
  FEEDBACK: 'message-square',
  ERROR: 'bug',
};

const RISK_LABELS: Record<CoachRiskReason, string> = {
  INACTIVE: 'absent depuis 14 j',
  NO_PLAN: 'rien de planifié',
  NO_ATHLETE: 'aucun athlète',
};

/**
 * Le cockpit d'administration.
 *
 * <p><b>Ce qu'il remplace.</b> Une page de compteurs cumulés (clubs, comptes, séances…) qui ne
 * bougeaient presque pas d'une semaine à l'autre et ne disaient pas si l'application servait.
 * Elle tenait aussi en un seul appel : la moindre donnée inattendue la laissait vide.</p>
 *
 * <p><b>L'ordre de lecture.</b> La santé de l'exploitation tient en une ligne ; viennent ensuite
 * les six indicateurs qui suivent le chemin de la valeur (des coachs actifs aux clubs payants),
 * chacun avec sa tendance sur douze semaines et une cible réglable ; puis ce qui demande une
 * action, ce qui s'est passé depuis hier, et les coachs à relancer. Les compteurs d'avant restent
 * accessibles, repliés en bas.</p>
 *
 * <p><b>Chaque bloc vit seul.</b> Un appel par bloc, chacun avec son chargement et son échec :
 * une erreur sur le fil du jour n'empêche plus de lire les indicateurs.</p>
 */
@Component({
  selector: 'app-admin-dashboard',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterLink, FormsModule, IconComponent, SkeletonComponent, DecimalPipe, DatePipe],
  templateUrl: './admin-dashboard.component.html',
  styleUrl: './admin-dashboard.component.scss',
})
export class AdminDashboardComponent implements OnInit {
  private readonly admin = inject(AdminService);
  private readonly toast = inject(ToastService);

  readonly sparkW = SPARK_W;
  readonly sparkH = SPARK_H;

  readonly health = signal<Block<CockpitHealth>>(idle());
  readonly kpis = signal<Block<CockpitKpis>>(idle());
  readonly overview = signal<Block<AdminOverview>>(idle());
  readonly feed = signal<Block<CockpitFeedItem[]>>(idle());
  readonly atRisk = signal<Block<CoachAtRisk[]>>(idle());
  readonly funnel = signal<Block<ActivationFunnel>>(idle());
  readonly loadedAt = signal<Date | null>(null);

  /** Indicateur dont la cible est en cours d'édition, et la valeur saisie (en unité affichée). */
  readonly editing = signal<string | null>(null);
  targetInput: number | null = null;
  readonly saving = signal(false);

  readonly tiles = computed<KpiTile[]>(() => {
    const list = this.kpis().data?.kpis;
    if (!Array.isArray(list)) return [];
    const out: KpiTile[] = [];
    for (const k of list) {
      try {
        if (k && typeof k === 'object') out.push(toTile(k));
      } catch {
        // Une tuile illisible ne doit pas emporter les cinq autres.
      }
    }
    return out;
  });

  readonly signals = computed<AdminSignal[]>(() => {
    const s = this.overview().data?.signals;
    return Array.isArray(s) ? s.filter((x) => x && typeof x === 'object') : [];
  });

  readonly feedItems = computed(() => {
    const f = this.feed().data;
    return Array.isArray(f) ? f.filter((x) => x && x.at) : [];
  });

  readonly coachesToCall = computed(() => {
    const list = this.atRisk().data;
    return Array.isArray(list) ? list.slice(0, 5) : [];
  });

  readonly funnelSteps = computed(() => {
    const f = this.funnel().data;
    const steps = Array.isArray(f?.steps) ? f!.steps : [];
    const top = Math.max(1, f?.registered ?? 0, ...steps.map((s) => s?.count ?? 0));
    return steps.map((s) => ({
      key: s.key,
      label: s.label,
      hint: s.hint,
      count: s.count ?? 0,
      pct: Math.round(((s.count ?? 0) / top) * 100),
    }));
  });

  /** Ligne de santé : un état global, puis le détail qui mène à l'écran concerné. */
  readonly healthState = computed<'ok' | 'warn' | 'bad' | null>(() => {
    const h = this.health().data;
    if (!h) return null;
    // Une tâche planifiée en échec, ou une rafale d'erreurs neuves : quelque chose est cassé.
    // Quelques erreurs ou une montre qui ne synchronise plus : à regarder, sans urgence.
    if ((h.failingTasks ?? 0) > 0 || (h.openErrors24h ?? 0) >= 5) return 'bad';
    if ((h.openErrors24h ?? 0) > 0 || (h.syncIssues ?? 0) > 0) return 'warn';
    return 'ok';
  });

  ngOnInit(): void {
    this.load();
  }

  load(): void {
    this.loadedAt.set(new Date());
    this.fetch(this.health, this.admin.cockpitHealth());
    this.fetch(this.kpis, this.admin.cockpitKpis());
    this.fetch(this.overview, this.admin.overview());
    this.fetch(this.feed, this.admin.cockpitFeed(48));
    this.fetch(this.atRisk, this.admin.coachesAtRisk());
    this.fetch(this.funnel, this.admin.funnel(30));
  }

  private fetch<T>(target: WritableSignal<Block<T>>, source: Observable<T>): void {
    target.set({ loading: true, failed: false, data: target().data });
    source.subscribe({
      next: (data) => target.set({ loading: false, failed: false, data }),
      error: () => target.set({ loading: false, failed: true, data: null }),
    });
  }

  reloadKpis(): void {
    this.fetch(this.kpis, this.admin.cockpitKpis());
  }

  // --- Cibles ---------------------------------------------------------------------------------

  editTarget(t: KpiTile): void {
    this.editing.set(t.key);
    this.targetInput =
      t.targetRaw == null ? null : t.unit === 'percent' ? Math.round(t.targetRaw * 100) : t.targetRaw;
  }

  cancelTarget(): void {
    this.editing.set(null);
  }

  saveTarget(t: KpiTile): void {
    const raw = this.targetInput;
    const call =
      raw == null || (raw as unknown) === ''
        ? this.admin.clearCockpitTarget(t.key)
        : this.admin.setCockpitTarget(t.key, t.unit === 'percent' ? Number(raw) / 100 : Number(raw));
    this.saving.set(true);
    call.subscribe({
      next: () => {
        this.saving.set(false);
        this.editing.set(null);
        this.toast.success(raw == null ? 'Cible retirée.' : 'Cible enregistrée.');
        this.reloadKpis();
      },
      error: () => this.saving.set(false),
    });
  }

  // --- Aides de gabarit -----------------------------------------------------------------------

  signalPath(s: AdminSignal): string {
    return (s.actionRoute ?? '').split('?')[0];
  }

  signalParams(s: AdminSignal): Record<string, string> {
    const raw = (s.actionRoute ?? '').split('?')[1];
    if (!raw) return {};
    const params: Record<string, string> = {};
    new URLSearchParams(raw).forEach((value, key) => (params[key] = value));
    return params;
  }

  signalIcon(s: AdminSignal): string {
    return s.severity === 'CRITICAL' ? 'alert-triangle' : s.severity === 'WARNING' ? 'info' : 'lightbulb';
  }

  feedIcon(kind: CockpitFeedKind): string {
    return FEED_ICONS[kind] ?? 'circle';
  }

  riskLabel(reasons: CoachRiskReason[] | null | undefined): string {
    return (Array.isArray(reasons) ? reasons : []).map((r) => RISK_LABELS[r] ?? r).join(' · ');
  }

  integrationBadge(status: string): string {
    return status === 'OK' ? 'badge-success' : status === 'WARNING' ? 'badge-warning' : 'badge-neutral';
  }

  /** Durée lisible depuis un instant : « il y a 3 h », « il y a 2 j ». */
  since(iso: string | null | undefined): string {
    if (!iso) return '';
    const ms = Date.now() - new Date(iso).getTime();
    if (!Number.isFinite(ms)) return '';
    const min = Math.max(0, Math.round(ms / 60000));
    if (min < 60) return `il y a ${min} min`;
    const h = Math.round(min / 60);
    if (h < 48) return `il y a ${h} h`;
    return `il y a ${Math.round(h / 24)} j`;
  }
}
