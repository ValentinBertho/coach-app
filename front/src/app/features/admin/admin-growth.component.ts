import { DatePipe, DecimalPipe, PercentPipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, OnInit, computed, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import {
  AdminAnnouncement,
  AutoNudges,
  GrowthHistory,
  GrowthMetricHistory,
  NudgeKind,
  SignupSources,
} from '../../core/models/admin.model';
import { AdminService } from '../../core/services/admin.service';
import { ToastService } from '../../core/services/toast.service';
import { IconComponent } from '../../shared/components/icon/icon.component';

/**
 * Croissance : d'où viennent les inscrits, combien d'essais deviennent des comptes, ce que les
 * utilisateurs disent (NPS), les relances automatiques des coachs qui n'ont pas démarré, et
 * l'historique semaine par semaine des indicateurs du cockpit.
 *
 * <p>Comme ailleurs dans le hub, chaque bloc se charge et échoue seul.</p>
 */
@Component({
  selector: 'app-admin-growth',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [DatePipe, DecimalPipe, PercentPipe, RouterLink, IconComponent],
  templateUrl: './admin-growth.component.html',
  styleUrls: ['./admin-list.scss', './admin-usage.component.scss', './admin-insights.component.scss',
    './admin-growth.component.scss'],
})
export class AdminGrowthComponent implements OnInit {
  private readonly admin = inject(AdminService);
  private readonly toast = inject(ToastService);

  readonly sources = signal<SignupSources | null>(null);
  readonly history = signal<GrowthHistory | null>(null);
  readonly nudges = signal<AutoNudges | null>(null);
  readonly nps = signal<AdminAnnouncement | null | undefined>(undefined);
  readonly failed = signal<Set<string>>(new Set());
  readonly days = signal(90);
  readonly toggling = signal(false);
  readonly snapping = signal(false);
  readonly confirmEnable = signal(false);

  readonly nudgeLabels: Record<NudgeKind, string> = {
    NO_ATHLETE: 'Aucun athlète après 3 jours',
    NO_WORKOUT: 'Aucune séance après 7 jours',
  };

  /** Les semaines affichées : les 12 dernières photos, de la plus ancienne à la plus récente. */
  readonly shownWeeks = computed(() => {
    const h = this.history();
    if (!h) return { weeks: [] as string[], from: 0 };
    const from = Math.max(0, h.weeks.length - 12);
    return { weeks: h.weeks.slice(from), from };
  });

  ngOnInit(): void {
    this.loadSources();
    this.loadHistory();
    this.loadNudges();
    this.admin.announcements().subscribe({
      next: (list) => this.nps.set(list.find((a) => a.kind === 'NPS') ?? null),
      error: () => this.fail('nps'),
    });
  }

  setDays(d: number): void {
    this.days.set(d);
    this.loadSources();
  }

  loadSources(): void {
    this.clear('sources');
    this.sources.set(null);
    this.admin.signupSources(this.days()).subscribe({
      next: (v) => this.sources.set(v),
      error: () => this.fail('sources'),
    });
  }

  loadHistory(): void {
    this.clear('history');
    this.admin.growthHistory(26).subscribe({
      next: (v) => this.history.set(v),
      error: () => this.fail('history'),
    });
  }

  loadNudges(): void {
    this.clear('nudges');
    this.admin.autoNudges().subscribe({
      next: (v) => this.nudges.set(v),
      error: () => this.fail('nudges'),
    });
  }

  /** Activer demande une seconde pression : des e-mails partiront vers de vrais coachs. */
  toggleNudges(n: AutoNudges): void {
    if (!n.enabled && !this.confirmEnable()) {
      this.confirmEnable.set(true);
      return;
    }
    this.confirmEnable.set(false);
    this.toggling.set(true);
    this.admin.setAutoNudges(!n.enabled).subscribe({
      next: (v) => {
        this.toggling.set(false);
        this.nudges.set(v);
        this.toast.success(v.enabled ? 'Relances automatiques activées.' : 'Relances automatiques coupées.');
      },
      error: () => {
        this.toggling.set(false);
        this.toast.error("Le réglage n'a pas pu être enregistré.");
      },
    });
  }

  snapshotNow(): void {
    this.snapping.set(true);
    this.admin.snapshotNow().subscribe({
      next: (v) => {
        this.snapping.set(false);
        this.history.set(v);
        this.toast.success('Photo prise.');
      },
      error: () => {
        this.snapping.set(false);
        this.toast.error("La photo n'a pas pu être prise.");
      },
    });
  }

  share(part: number, whole: number): number {
    return whole ? part / whole : 0;
  }

  signed(n: number | null): string {
    if (n === null) return '—';
    return n > 0 ? `+${n}` : String(n);
  }

  /** Valeurs des semaines affichées pour un indicateur. */
  shownValues(m: GrowthMetricHistory): (number | null)[] {
    return m.values.slice(this.shownWeeks().from);
  }

  /** Écart avec la semaine d'avant : ▲ / ▼, pour lire la tendance d'un coup d'œil. */
  trend(m: GrowthMetricHistory, i: number): 'up' | 'down' | null {
    const values = this.shownValues(m);
    const cur = values[i], prev = i > 0 ? values[i - 1] : null;
    if (cur === null || prev === null || cur === prev) return null;
    return cur > prev ? 'up' : 'down';
  }

  isFailed(block: string): boolean {
    return this.failed().has(block);
  }

  private fail(block: string): void {
    this.failed.update((s) => new Set(s).add(block));
  }

  private clear(block: string): void {
    this.failed.update((s) => {
      const n = new Set(s);
      n.delete(block);
      return n;
    });
  }
}
