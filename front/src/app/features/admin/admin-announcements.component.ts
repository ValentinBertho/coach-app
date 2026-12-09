import { DatePipe, DecimalPipe, PercentPipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { HttpErrorResponse } from '@angular/common/http';
import {
  AdminAnnouncement,
  AnnouncementAudience,
  AnnouncementKind,
  AnnouncementRequest,
  NpsResult,
} from '../../core/models/admin.model';
import { AdminService } from '../../core/services/admin.service';
import { ToastService } from '../../core/services/toast.service';
import { IconComponent } from '../../shared/components/icon/icon.component';

interface Draft {
  kind: AnnouncementKind;
  title: string;
  body: string;
  audience: AnnouncementAudience;
  linkUrl: string;
  linkLabel: string;
  /** Valeurs d'un champ datetime-local (heure locale, sans fuseau). */
  startsAt: string;
  endsAt: string;
}

/**
 * Annonces dans l'app : un bandeau en haut de l'écran des coachs et des athlètes, pour une
 * nouveauté ou une maintenance prévue, avec sa portée (vue, cliquée, fermée).
 */
@Component({
  selector: 'app-admin-announcements',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [DatePipe, DecimalPipe, PercentPipe, FormsModule, IconComponent],
  templateUrl: './admin-announcements.component.html',
  styleUrls: ['./admin-list.scss', './admin-usage.component.scss', './admin-announcements.component.scss'],
})
export class AdminAnnouncementsComponent implements OnInit {
  private readonly admin = inject(AdminService);
  private readonly toast = inject(ToastService);

  readonly list = signal<AdminAnnouncement[] | null>(null);
  readonly failed = signal(false);
  readonly editingId = signal<string | null>(null);
  readonly formOpen = signal(false);
  readonly saving = signal(false);
  readonly confirmDelete = signal<string | null>(null);
  draft: Draft = AdminAnnouncementsComponent.emptyDraft();

  /** Résultat NPS ouvert sous le tableau. */
  readonly npsOpen = signal<NpsResult | null>(null);
  readonly npsLoading = signal<string | null>(null);
  readonly scale = [0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10];
  static readonly NPS_QUESTION = 'Recommanderais-tu Darilab à un ami ou à un collègue ?';

  readonly audienceLabels: Record<AnnouncementAudience, string> = {
    ALL: 'Tout le monde',
    COACHES: 'Les coachs',
    ATHLETES: 'Les athlètes',
  };

  ngOnInit(): void {
    this.load();
  }

  load(): void {
    this.failed.set(false);
    this.admin.announcements().subscribe({
      next: (v) => this.list.set(v),
      error: () => this.failed.set(true),
    });
  }

  newAnnouncement(): void {
    this.draft = AdminAnnouncementsComponent.emptyDraft();
    this.editingId.set(null);
    this.formOpen.set(true);
  }

  edit(a: AdminAnnouncement): void {
    this.draft = {
      kind: a.kind ?? 'INFO',
      title: a.title,
      body: a.body ?? '',
      audience: a.audience,
      linkUrl: a.linkUrl ?? '',
      linkLabel: a.linkLabel ?? '',
      startsAt: AdminAnnouncementsComponent.toLocalInput(a.startsAt),
      endsAt: a.endsAt ? AdminAnnouncementsComponent.toLocalInput(a.endsAt) : '',
    };
    this.editingId.set(a.id);
    this.formOpen.set(true);
  }

  cancel(): void {
    this.formOpen.set(false);
    this.editingId.set(null);
  }

  save(): void {
    if (!this.draft.title.trim()) return;
    const nps = this.draft.kind === 'NPS';
    const body: AnnouncementRequest = {
      kind: this.draft.kind,
      title: this.draft.title.trim(),
      body: this.draft.body.trim() || null,
      audience: this.draft.audience,
      linkUrl: nps ? null : this.draft.linkUrl.trim() || null,
      linkLabel: nps ? null : this.draft.linkLabel.trim() || null,
      startsAt: this.draft.startsAt ? new Date(this.draft.startsAt).toISOString() : null,
      endsAt: this.draft.endsAt ? new Date(this.draft.endsAt).toISOString() : null,
    };
    const id = this.editingId();
    this.saving.set(true);
    (id ? this.admin.updateAnnouncement(id, body) : this.admin.createAnnouncement(body)).subscribe({
      next: () => {
        this.saving.set(false);
        this.formOpen.set(false);
        this.editingId.set(null);
        this.toast.success(id ? 'Annonce modifiée.' : 'Annonce publiée.');
        this.load();
      },
      error: (e: HttpErrorResponse) => {
        this.saving.set(false);
        this.toast.error(e.error?.message ?? "L'annonce n'a pas pu être enregistrée.");
      },
    });
  }

  toggleActive(a: AdminAnnouncement): void {
    this.admin
      .updateAnnouncement(a.id, {
        kind: a.kind,
        title: a.title,
        body: a.body,
        audience: a.audience,
        linkUrl: a.linkUrl,
        linkLabel: a.linkLabel,
        startsAt: a.startsAt,
        endsAt: a.endsAt,
        active: !a.active,
      })
      .subscribe({
        next: () => {
          this.toast.success(a.active ? 'Annonce retirée.' : 'Annonce réactivée.');
          this.load();
        },
        error: () => this.toast.error("L'annonce n'a pas pu être modifiée."),
      });
  }

  remove(a: AdminAnnouncement): void {
    if (this.confirmDelete() !== a.id) {
      // Deux temps, sans boîte de dialogue : le premier clic arme, le second supprime.
      this.confirmDelete.set(a.id);
      return;
    }
    this.confirmDelete.set(null);
    this.admin.deleteAnnouncement(a.id).subscribe({
      next: () => {
        this.toast.success('Annonce supprimée.');
        this.load();
      },
      error: () => this.toast.error("L'annonce n'a pas pu être supprimée."),
    });
  }

  /** Passer en question NPS pré-remplit la question d'usage, qu'on peut reformuler. */
  setKind(kind: AnnouncementKind): void {
    this.draft.kind = kind;
    if (kind === 'NPS' && !this.draft.title.trim()) this.draft.title = AdminAnnouncementsComponent.NPS_QUESTION;
  }

  toggleNps(a: AdminAnnouncement): void {
    if (this.npsOpen()?.announcementId === a.id) {
      this.npsOpen.set(null);
      return;
    }
    this.npsLoading.set(a.id);
    this.admin.announcementNps(a.id).subscribe({
      next: (r) => {
        this.npsLoading.set(null);
        this.npsOpen.set(r);
      },
      error: () => {
        this.npsLoading.set(null);
        this.toast.error("Les réponses n'ont pas pu être chargées.");
      },
    });
  }

  /** Hauteur relative d'une barre de la répartition des notes. */
  barHeight(r: NpsResult, n: number): number {
    const max = Math.max(1, ...r.distribution);
    return (n / max) * 100;
  }

  scoreClass(score: number): string {
    return score >= 9 ? 'nps-pro' : score >= 7 ? 'nps-pas' : 'nps-det';
  }

  signed(n: number | null): string {
    if (n === null) return '—';
    return n > 0 ? `+${n}` : String(n);
  }

  rate(part: number, whole: number): number | null {
    return whole ? part / whole : null;
  }

  status(a: AdminAnnouncement): { label: string; cls: string } {
    if (a.live) return { label: 'En ligne', cls: 'badge-success' };
    if (!a.active) return { label: 'Retirée', cls: 'badge-neutral' };
    if (new Date(a.startsAt) > new Date()) return { label: 'Programmée', cls: 'badge-info' };
    return { label: 'Terminée', cls: 'badge-neutral' };
  }

  private static emptyDraft(): Draft {
    return { kind: 'INFO', title: '', body: '', audience: 'ALL', linkUrl: '', linkLabel: '', startsAt: '', endsAt: '' };
  }

  /** ISO → valeur d'un champ datetime-local, en heure locale. */
  static toLocalInput(iso: string): string {
    const d = new Date(iso);
    const pad = (n: number) => String(n).padStart(2, '0');
    return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}T${pad(d.getHours())}:${pad(d.getMinutes())}`;
  }
}
