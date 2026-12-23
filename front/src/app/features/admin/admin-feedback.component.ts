import { HttpClient } from '@angular/common/http';
import { DatePipe } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import {
  ChangeDetectionStrategy,
  Component,
  OnInit,
  inject,
  signal,
} from '@angular/core';
import { environment } from '../../../environments/environment';
import { ToastService } from '../../core/services/toast.service';
import { IconComponent } from '../../shared/components/icon/icon.component';

type FeedbackKind = 'BUG' | 'IDEA' | 'QUESTION';
type FeedbackStatus = 'NEW' | 'PLANNED' | 'DONE' | 'HANDLED';

interface BetaFeedback {
  id: string;
  kind: FeedbackKind;
  message: string;
  page: string | null;
  appVersion: string | null;
  userAgent: string | null;
  correlationId: string | null;
  status: FeedbackStatus;
  authorName: string | null;
  createdAt: string;
  userId?: string | null;
  reply?: string | null;
  repliedAt?: string | null;
}

interface Page<T> {
  content: T[];
  totalElements: number;
}

const KIND_LABELS: Record<FeedbackKind, string> = {
  BUG: 'Bug',
  IDEA: 'Idée',
  QUESTION: 'Question',
};
const KIND_BADGES: Record<FeedbackKind, string> = {
  BUG: 'badge-danger',
  IDEA: 'badge-info',
  QUESTION: 'badge-neutral',
};

const STATUS_LABELS: Record<FeedbackStatus, string> = {
  NEW: 'Nouveau',
  PLANNED: 'Prévu',
  DONE: 'Fait',
  HANDLED: 'Classé',
};
const STATUS_BADGES: Record<FeedbackStatus, string> = {
  NEW: 'badge-warning',
  PLANNED: 'badge-info',
  DONE: 'badge-success',
  HANDLED: 'badge-neutral',
};

/**
 * File des retours de bêta (back-office plateforme).
 *
 * <p>C'est la contrepartie du panneau « Signaler un problème ». Sans écran de lecture, le canal
 * de retour n'en est pas un : les messages tomberaient dans une table que personne n'ouvre.</p>
 *
 * <p>La vue par défaut est « à traiter », parce que c'est la question du matin. Le contexte
 * technique est affiché sous chaque message plutôt que replié : c'est précisément ce qu'on
 * cherche en le lisant, et il est court.</p>
 */
@Component({
  selector: 'app-admin-feedback',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [DatePipe, FormsModule, RouterLink, IconComponent],
  template: `
    <header class="page-head">
      <div>
        <h1>Retours de bêta</h1>
        <p class="subtitle">
          Ce que les testeurs signalent depuis l'application.
        </p>
      </div>
      <div class="filters" role="group" aria-label="Filtrer par statut">
        @for (f of filters; track f.value) {
          <button
            type="button"
            class="btn btn-sm"
            [class.btn-primary]="filter() === f.value"
            [class.btn-ghost]="filter() !== f.value"
            (click)="setFilter(f.value)"
          >
            {{ f.label }}
          </button>
        }
      </div>
    </header>

    @if (loading()) {
      <p class="field-hint">Chargement…</p>
    } @else if (failed()) {
      <!-- Une liste vidée par une erreur se lisait « aucun retour » : on nomme l'échec. -->
      <div class="card alert alert-danger fb-error">
        <div>
          <strong>Les retours n'ont pas pu être chargés.</strong>
          <p class="field-hint">
            Rien n'est affiché : un écran vide ferait croire à zéro retour.
          </p>
        </div>
        <button type="button" class="btn btn-primary btn-sm" (click)="reload()">
          Réessayer
        </button>
      </div>
    } @else if (items().length === 0) {
      <div class="card empty">
        <app-icon name="inbox" [size]="28" />
        <p>
          <strong
            >Aucun retour {{ filter() === 'NEW' ? 'à traiter' : '' }}.</strong
          >
        </p>
        <p class="field-hint">
          Les retours envoyés depuis l'application arrivent ici.
        </p>
      </div>
    } @else {
      <ul class="fb-list">
        @for (f of items(); track f.id) {
          <li class="card fb">
            <div class="fb__head">
              <span class="badge" [class]="kindBadges[f.kind]">{{
                kindLabels[f.kind]
              }}</span>
              @if (f.userId) {
                <a class="fb__who" [routerLink]="['/admin/users', f.userId]">{{ f.authorName || 'Auteur' }}</a>
              } @else {
                <span class="fb__who">Compte supprimé</span>
              }
              <span class="fb__when">{{ f.createdAt | date: 'dd/MM/yyyy HH:mm' }}</span>
              <label class="sr-only" [for]="'st-' + f.id">Statut</label>
              <select [id]="'st-' + f.id" class="form-control fb__status" [ngModel]="f.status"
                      (ngModelChange)="setStatus(f, $event)" [attr.data-status]="f.status">
                @for (st of statuses; track st) { <option [value]="st">{{ statusLabels[st] }}</option> }
              </select>
            </div>
            <p class="fb__msg">{{ f.message }}</p>
            <dl class="fb__ctx">
              @if (f.page) {
                <div>
                  <dt>Page</dt>
                  <dd>{{ f.page }}</dd>
                </div>
              }
              @if (f.appVersion) {
                <div>
                  <dt>Version</dt>
                  <dd>{{ f.appVersion }}</dd>
                </div>
              }
              @if (f.correlationId) {
                <div>
                  <dt>Erreur</dt>
                  <dd class="mono">{{ f.correlationId }}</dd>
                </div>
              }
              @if (f.userAgent) {
                <div class="ua">
                  <dt>Navigateur</dt>
                  <dd>{{ f.userAgent }}</dd>
                </div>
              }
            </dl>
            @if (f.reply) {
              <div class="fb__reply">
                <span class="field-hint">Réponse envoyée le {{ f.repliedAt | date: 'dd/MM/yyyy HH:mm' }}</span>
                <p>{{ f.reply }}</p>
              </div>
            } @else if (replying() === f.id) {
              <form class="fb__form" (ngSubmit)="sendReply(f)">
                <label class="sr-only" [for]="'rep-' + f.id">Réponse</label>
                <textarea [id]="'rep-' + f.id" class="form-control" rows="4" name="reply" maxlength="4000"
                          [(ngModel)]="replyText" placeholder="Bonjour, merci pour ton retour…"></textarea>
                <div class="fb__form-actions">
                  <label class="field-hint" [for]="'rep-st-' + f.id">Puis passer le retour en</label>
                  <select [id]="'rep-st-' + f.id" class="form-control fb__status" name="replyStatus" [(ngModel)]="replyStatus">
                    @for (st of statuses; track st) { <option [value]="st">{{ statusLabels[st] }}</option> }
                  </select>
                  <button type="button" class="btn btn-ghost btn-sm" (click)="replying.set(null)">Annuler</button>
                  <button type="submit" class="btn btn-primary btn-sm" [disabled]="sending() || !replyText.trim()">
                    {{ sending() ? 'Envoi…' : 'Envoyer par e-mail' }}
                  </button>
                </div>
              </form>
            } @else if (f.userId) {
              <button type="button" class="btn btn-ghost btn-sm fb__reply-btn" (click)="startReply(f)">
                <app-icon name="mail" [size]="14" /> Répondre à l'auteur
              </button>
            }
          </li>
        }
      </ul>
    }
  `,
  styles: [
    `
      .page-head {
        display: flex;
        align-items: flex-start;
        justify-content: space-between;
        gap: var(--sp-4);
        flex-wrap: wrap;
        margin-bottom: var(--sp-5);
      }
      .filters {
        display: flex;
        gap: var(--sp-2);
      }
      .fb-error {
        display: flex;
        align-items: center;
        justify-content: space-between;
        gap: var(--sp-4);
      }
      .empty {
        display: flex;
        flex-direction: column;
        align-items: center;
        gap: var(--sp-2);
        padding: var(--sp-7);
        color: var(--ink-3);
        text-align: center;
      }
      .empty p {
        margin: 0;
      }
      .fb-list {
        list-style: none;
        margin: 0;
        padding: 0;
        display: flex;
        flex-direction: column;
        gap: var(--sp-3);
      }
      .fb {
        padding: var(--sp-4);
      }
      .fb__head {
        display: flex;
        align-items: center;
        gap: var(--sp-3);
        flex-wrap: wrap;
        margin-bottom: var(--sp-3);
      }
      .fb__who {
        font-weight: 600;
        color: var(--ink);
        text-decoration: none;
      }
      a.fb__who:hover {
        color: var(--primary);
      }
      .fb__status {
        width: auto;
        min-height: 0;
        padding: 4px 28px 4px 10px;
        font-size: var(--text-sm);
      }
      .fb__reply {
        margin-top: var(--sp-3);
        padding: var(--sp-3);
        border: 1px solid var(--hairline);
        border-radius: var(--radius-md);
        background: var(--surface-2, transparent);
      }
      .fb__reply p {
        margin: 4px 0 0;
        white-space: pre-wrap;
      }
      .fb__form {
        margin-top: var(--sp-3);
        display: flex;
        flex-direction: column;
        gap: var(--sp-2);
      }
      .fb__form-actions {
        display: flex;
        align-items: center;
        gap: var(--sp-2);
        flex-wrap: wrap;
        justify-content: flex-end;
      }
      .fb__reply-btn {
        margin-top: var(--sp-3);
      }
      .fb__when {
        color: var(--ink-3);
        font-size: var(--text-sm);
        margin-right: auto;
      }
      .fb__msg {
        margin: 0 0 var(--sp-3);
        white-space: pre-wrap;
        color: var(--ink);
      }
      .fb__ctx {
        display: flex;
        flex-wrap: wrap;
        gap: var(--sp-2) var(--sp-5);
        margin: 0;
        padding-top: var(--sp-3);
        border-top: 1px solid var(--hairline);
      }
      .fb__ctx div {
        display: flex;
        flex-direction: column;
        gap: 1px;
        min-width: 0;
      }
      .fb__ctx dt {
        color: var(--ink-3);
        font-size: var(--text-2xs);
        font-weight: 700;
        text-transform: uppercase;
        letter-spacing: 0.03em;
      }
      .fb__ctx dd {
        margin: 0;
        font-size: var(--text-sm);
        color: var(--ink-2);
      }
      .fb__ctx .ua {
        flex-basis: 100%;
      }
      .fb__ctx .ua dd {
        overflow-wrap: anywhere;
      }
      .mono {
        font-family: var(--font-mono);
        font-variant-numeric: tabular-nums;
      }
    `,
  ],
})
export class AdminFeedbackComponent implements OnInit {
  private readonly http = inject(HttpClient);
  private readonly toast = inject(ToastService);
  private readonly base = `${environment.apiUrl}/feedback`;

  readonly kindLabels = KIND_LABELS;
  readonly kindBadges = KIND_BADGES;

  readonly items = signal<BetaFeedback[]>([]);
  readonly loading = signal(true);
  readonly failed = signal(false);
  /** « À traiter » par défaut : c'est la question qu'on se pose en ouvrant l'écran. */
  readonly filter = signal<FeedbackStatus | 'ALL'>('NEW');

  readonly filters: { value: FeedbackStatus | 'ALL'; label: string }[] = [
    { value: 'NEW', label: 'À traiter' },
    { value: 'PLANNED', label: 'Prévus' },
    { value: 'DONE', label: 'Faits' },
    { value: 'HANDLED', label: 'Classés' },
    { value: 'ALL', label: 'Tous' },
  ];
  readonly statuses: FeedbackStatus[] = ['NEW', 'PLANNED', 'DONE', 'HANDLED'];
  readonly statusLabels = STATUS_LABELS;
  readonly statusBadges = STATUS_BADGES;

  /** Retour auquel on est en train de répondre. */
  readonly replying = signal<string | null>(null);
  readonly sending = signal(false);
  replyText = '';
  replyStatus: FeedbackStatus = 'HANDLED';

  ngOnInit(): void {
    this.load();
  }

  setFilter(value: FeedbackStatus | 'ALL'): void {
    this.filter.set(value);
    this.load();
  }

  /** Rechargement depuis l'état d'erreur. */
  reload(): void {
    this.load();
  }

  private load(): void {
    this.loading.set(true);
    this.failed.set(false);
    const f = this.filter();
    const url = f === 'ALL' ? this.base : `${this.base}?status=${f}`;
    this.http.get<Page<BetaFeedback>>(url).subscribe({
      next: (p) => {
        this.items.set(p.content ?? []);
        this.loading.set(false);
      },
      error: () => {
        this.items.set([]);
        this.failed.set(true);
        this.loading.set(false);
      },
    });
  }

  /**
   * Un retour suit la feuille de route : nouveau, prévu, fait, ou classé sans suite. Les testeurs
   * voient que leurs retours servent quand on leur répond ; le statut garde la trace de quoi.
   */
  setStatus(f: BetaFeedback, status: FeedbackStatus): void {
    this.http.patch<void>(`${this.base}/${f.id}?status=${status}`, {}).subscribe({
      next: () => {
        this.toast.success(`Retour passé en « ${STATUS_LABELS[status]} ».`);
        this.load();
      },
    });
  }

  startReply(f: BetaFeedback): void {
    this.replying.set(f.id);
    this.replyText = '';
    this.replyStatus = f.status === 'NEW' ? 'HANDLED' : f.status;
  }

  sendReply(f: BetaFeedback): void {
    const message = this.replyText.trim();
    if (!message) return;
    this.sending.set(true);
    this.http
      .post<void>(`${environment.apiUrl}/admin/feedback/${f.id}/reply`, { message, status: this.replyStatus })
      .subscribe({
        next: () => {
          this.sending.set(false);
          this.replying.set(null);
          this.toast.success('Réponse envoyée à l’auteur.');
          this.load();
        },
        error: () => this.sending.set(false),
      });
  }
}
