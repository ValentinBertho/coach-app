import { DatePipe, DecimalPipe, PercentPipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { HttpErrorResponse } from '@angular/common/http';
import {
  AdminAnnouncement,
  AnnouncementAudience,
  AnnouncementRequest,
} from '../../core/models/admin.model';
import { AdminService } from '../../core/services/admin.service';
import { ToastService } from '../../core/services/toast.service';
import { IconComponent } from '../../shared/components/icon/icon.component';

interface Draft {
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
    const body: AnnouncementRequest = {
      title: this.draft.title.trim(),
      body: this.draft.body.trim() || null,
      audience: this.draft.audience,
      linkUrl: this.draft.linkUrl.trim() || null,
      linkLabel: this.draft.linkLabel.trim() || null,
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
    return { title: '', body: '', audience: 'ALL', linkUrl: '', linkLabel: '', startsAt: '', endsAt: '' };
  }

  /** ISO → valeur d'un champ datetime-local, en heure locale. */
  static toLocalInput(iso: string): string {
    const d = new Date(iso);
    const pad = (n: number) => String(n).padStart(2, '0');
    return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}T${pad(d.getHours())}:${pad(d.getMinutes())}`;
  }
}
