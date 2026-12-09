import { DatePipe, DecimalPipe } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  OnInit,
  inject,
  signal,
} from '@angular/core';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import {
  AdminErrorEvent,
  AdminErrorSummary,
  ErrorEventSource,
  ErrorEventStatus,
} from '../../core/models/admin.model';
import { AdminService } from '../../core/services/admin.service';
import { ToastService } from '../../core/services/toast.service';
import { IconComponent } from '../../shared/components/icon/icon.component';
import { routeLabel } from './route-label';

/**
 * Journal d'erreurs du hub de pilotage : erreurs serveur (journal ERROR, requêtes en 500 comme
 * tâches planifiées) et erreurs JavaScript des navigateurs, regroupées par empreinte.
 *
 * <p>Une <b>file</b>, pas un flux de journaux : « à traiter » par défaut, et chaque ligne se
 * clôt (résolue, ignorée) avec une note. Une erreur résolue qui revient se rouvre d'elle-même
 * et passe en tête — c'est le cas qu'on veut voir en premier.</p>
 */
@Component({
  selector: 'app-admin-errors',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [DatePipe, DecimalPipe, FormsModule, RouterLink, IconComponent],
  templateUrl: './admin-errors.component.html',
  styleUrls: ['./admin-list.scss', './admin-errors.component.scss'],
})
export class AdminErrorsComponent implements OnInit {
  private readonly admin = inject(AdminService);
  private readonly toast = inject(ToastService);

  readonly statusFilters: { value: ErrorEventStatus | null; label: string }[] = [
    { value: 'OPEN', label: 'À traiter' },
    { value: 'RESOLVED', label: 'Résolues' },
    { value: 'IGNORED', label: 'Ignorées' },
    { value: null, label: 'Toutes' },
  ];
  readonly sourceFilters: { value: ErrorEventSource | null; label: string }[] = [
    { value: null, label: 'Toutes sources' },
    { value: 'SERVER', label: 'Serveur' },
    { value: 'CLIENT', label: 'Navigateur' },
  ];

  readonly status = signal<ErrorEventStatus | null>('OPEN');
  readonly source = signal<ErrorEventSource | null>(null);
  readonly items = signal<AdminErrorEvent[]>([]);
  readonly total = signal(0);
  readonly page = signal(0);
  readonly summary = signal<AdminErrorSummary | null>(null);
  readonly loading = signal(true);
  readonly failed = signal(false);
  readonly busy = signal<string | null>(null);
  /** Notes en cours de saisie, par erreur. */
  readonly notes: Record<string, string> = {};

  readonly label = routeLabel;

  ngOnInit(): void {
    this.reload();
  }

  setStatus(value: ErrorEventStatus | null): void {
    this.status.set(value);
    this.reload();
  }

  setSource(value: ErrorEventSource | null): void {
    this.source.set(value);
    this.reload();
  }

  reload(): void {
    this.page.set(0);
    this.items.set([]);
    this.fetch();
    this.admin.errorSummary().subscribe({ next: (s) => this.summary.set(s), error: () => undefined });
  }

  more(): void {
    this.page.update((p) => p + 1);
    this.fetch();
  }

  private fetch(): void {
    this.loading.set(true);
    this.failed.set(false);
    this.admin.errors(this.status(), this.source(), this.page()).subscribe({
      next: (p) => {
        this.items.update((list) => [...list, ...(p.content ?? [])]);
        this.total.set(p.totalElements ?? 0);
        this.loading.set(false);
      },
      error: () => {
        this.failed.set(true);
        this.loading.set(false);
      },
    });
  }

  setErrorStatus(e: AdminErrorEvent, status: ErrorEventStatus): void {
    this.busy.set(e.id);
    const note = this.notes[e.id] ?? e.note ?? null;
    this.admin.updateError(e.id, status, note).subscribe({
      next: (updated) => {
        this.busy.set(null);
        const messages: Record<ErrorEventStatus, string> = {
          RESOLVED: 'Erreur marquée résolue. Elle se rouvrira si elle revient.',
          IGNORED: 'Erreur ignorée : elle reste comptée, hors de la file.',
          OPEN: 'Erreur remise dans la file.',
        };
        this.toast.success(messages[status]);
        // Elle quitte la vue filtrée si son nouveau statut n'y a plus sa place.
        const filter = this.status();
        this.items.update((list) =>
          filter && filter !== updated.status
            ? list.filter((x) => x.id !== e.id)
            : list.map((x) => (x.id === e.id ? updated : x)),
        );
        if (filter && filter !== updated.status) this.total.update((t) => Math.max(0, t - 1));
        this.admin.errorSummary().subscribe({ next: (s) => this.summary.set(s), error: () => undefined });
      },
      error: () => {
        this.busy.set(null);
        this.toast.error("Le statut n'a pas pu être enregistré.");
      },
    });
  }

  copy(text: string | null): void {
    if (!text) return;
    navigator.clipboard?.writeText(text).then(
      () => this.toast.success('Copié.'),
      () => this.toast.error('Copie impossible.'),
    );
  }

  statusLabel(s: ErrorEventStatus): string {
    return s === 'OPEN' ? 'À traiter' : s === 'RESOLVED' ? 'Résolue' : 'Ignorée';
  }

  /** Nom de classe court : `com.coachrun.service.StravaSyncService` → `StravaSyncService`. */
  short(name: string | null): string {
    if (!name) return '';
    const i = name.lastIndexOf('.');
    return i >= 0 ? name.slice(i + 1) : name;
  }
}
