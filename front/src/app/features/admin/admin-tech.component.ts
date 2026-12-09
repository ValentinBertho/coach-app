import { DatePipe, DecimalPipe, PercentPipe } from '@angular/common';
import { RouterLink } from '@angular/router';
import { ChangeDetectionStrategy, Component, OnInit, computed, inject, signal } from '@angular/core';
import { ApiTimings, AppVersions, CockpitTasks, RouteTiming, SyncHealth } from '../../core/models/admin.model';
import { AdminService } from '../../core/services/admin.service';
import { IconComponent } from '../../shared/components/icon/icon.component';

/**
 * Santé technique : les synchros de montres par fournisseur et les temps de réponse de l'API.
 *
 * <p>Deux questions qu'on se posait en lisant les journaux Railway : « est-ce que les sorties
 * arrivent ? » et « est-ce que l'app est devenue lente depuis la dernière version ? ».</p>
 */
@Component({
  selector: 'app-admin-tech',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [DatePipe, DecimalPipe, PercentPipe, RouterLink, IconComponent],
  templateUrl: './admin-tech.component.html',
  styleUrls: ['./admin-list.scss', './admin-usage.component.scss', './admin-insights.component.scss', './admin-tech.component.scss'],
})
export class AdminTechComponent implements OnInit {
  private readonly admin = inject(AdminService);

  readonly sync = signal<SyncHealth | null>(null);
  readonly syncFailed = signal(false);
  readonly timings = signal<ApiTimings | null>(null);
  readonly timingsFailed = signal(false);
  readonly tasks = signal<CockpitTasks | null>(null);
  readonly tasksFailed = signal(false);
  readonly versions = signal<AppVersions | null>(null);
  readonly versionsFailed = signal(false);
  readonly showAllOutdated = signal(false);
  readonly days = signal(7);
  readonly periods = [1, 7, 30];
  readonly showAll = signal(false);

  readonly providerLabels: Record<string, string> = { STRAVA: 'Strava', GARMIN: 'Garmin', COROS: 'COROS' };

  readonly visibleRoutes = computed(() => {
    const t = this.timings();
    if (!t) return [];
    return this.showAll() ? t.routes : t.routes.slice(0, 25);
  });

  ngOnInit(): void {
    this.loadSync();
    this.loadTimings();
    this.loadTasks();
    this.loadVersions();
  }

  /**
   * Les tâches planifiées (imports Strava, rappels, résumés, purges) tournaient sans témoin : une
   * tâche en échec ne se voyait que dans les journaux Railway. Compteurs en mémoire, remis à zéro
   * à chaque démarrage.
   */
  loadTasks(): void {
    this.tasksFailed.set(false);
    this.admin.cockpitTasks().subscribe({
      next: (v) => this.tasks.set(v),
      error: () => this.tasksFailed.set(true),
    });
  }

  taskStatus(s: string): { label: string; badge: string } {
    switch (s) {
      case 'SUCCESS':
        return { label: 'OK', badge: 'badge-success' };
      case 'ERROR':
        return { label: 'Échec', badge: 'badge-danger' };
      case 'STARTED':
        return { label: 'En cours', badge: 'badge-info' };
      default:
        return { label: 'Pas encore lancée', badge: 'badge-neutral' };
    }
  }

  duration(ms: number | null): string {
    if (ms == null) return '—';
    return ms >= 1000 ? `${(ms / 1000).toFixed(ms >= 10000 ? 0 : 1)} s` : `${ms} ms`;
  }

  /**
   * Versions du front en circulation. Une PWA garde sa version en cache tant que le service
   * worker n'a pas pris la nouvelle : « bloqué » = vu depuis la mise en ligne, toujours en retard.
   */
  loadVersions(): void {
    this.versionsFailed.set(false);
    this.admin.appVersions(30).subscribe({
      next: (v) => this.versions.set(v),
      error: () => this.versionsFailed.set(true),
    });
  }

  share(part: number, whole: number): number {
    return whole ? part / whole : 0;
  }

  modeLabel(mode: string | null): string {
    return mode === 'standalone' ? 'Installée' : mode === 'browser' ? 'Navigateur' : '—';
  }

  loadSync(): void {
    this.syncFailed.set(false);
    this.admin.syncHealth().subscribe({
      next: (v) => this.sync.set(v),
      error: () => this.syncFailed.set(true),
    });
  }

  setDays(d: number): void {
    this.days.set(d);
    this.loadTimings();
  }

  loadTimings(): void {
    this.timingsFailed.set(false);
    this.timings.set(null);
    this.admin.apiTimings(this.days()).subscribe({
      next: (v) => this.timings.set(v),
      error: () => this.timingsFailed.set(true),
    });
  }

  providerName(p: string): string {
    return this.providerLabels[p] ?? p;
  }

  /** « < 300 ms », « > 3 s » : le 95e centile est connu à la tranche près. */
  p95Label(t: RouteTiming): string {
    if (t.p95Under === null) return '> 3 s';
    return t.p95Under >= 1000 ? `< ${t.p95Under / 1000} s` : `< ${t.p95Under} ms`;
  }

  p95Class(t: RouteTiming): string {
    if (t.p95Under === null || t.p95Under >= 3000) return 'badge-danger';
    if (t.p95Under >= 1000) return 'badge-warning';
    return 'badge-success';
  }

  /** Écart à la version précédente, affiché seulement s'il est franc (±20 % et 50 ms). */
  trend(t: RouteTiming): 'slower' | 'faster' | null {
    if (t.previousAvgMs === null) return null;
    const diff = t.avgMs - t.previousAvgMs;
    if (Math.abs(diff) < 50 || Math.abs(diff) < t.previousAvgMs * 0.2) return null;
    return diff > 0 ? 'slower' : 'faster';
  }
}
