import { DatePipe } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  OnInit,
  computed,
  inject,
  input,
  signal,
} from '@angular/core';
import { FormsModule } from '@angular/forms';
import { RelationPanel, RelationTarget, RelationTemplate } from '../../core/models/admin.model';
import { AdminService } from '../../core/services/admin.service';
import { ConfirmService } from '../../core/services/confirm.service';
import { ToastService } from '../../core/services/toast.service';
import { IconComponent } from '../../shared/components/icon/icon.component';

/** Remplace `{prenom}` par le prénom (premier mot du nom), ou retire la formule s'il manque. */
export function fillTemplate(text: string, fullName: string | null | undefined): string {
  const first = (fullName ?? '').trim().split(/\s+/)[0] ?? '';
  return first ? text.split('{prenom}').join(first) : text.split(' {prenom}').join('').split('{prenom}').join('');
}

/**
 * La relation avec un compte ou un club, sur sa fiche : étiquettes, rappels datés, notes, et pour
 * un compte, l'e-mail écrit depuis un modèle. Tout reste réservé aux administrateurs.
 *
 * <p>Avant, cette mémoire vivait dans une boîte mail et dans la tête : en ouvrant la fiche d'un
 * coach, rien ne disait qu'on lui avait promis un appel mardi.</p>
 */
@Component({
  selector: 'app-admin-relation-panel',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [DatePipe, FormsModule, IconComponent],
  template: `
    <section class="card arp" data-testid="relation-panel">
      <header class="arp__hd">
        <h2 class="arp__h2">Relation</h2>
        @if (type() === 'users' && email()) {
          <button type="button" class="btn btn-primary btn-sm" (click)="openCompose()">
            <app-icon name="mail" [size]="14" /> Écrire
          </button>
        }
      </header>

      @if (failed()) {
        <p class="field-hint">La relation n'a pas pu être chargée.</p>
      } @else if (panel(); as p) {

        @if (composing()) {
          <form class="arp__compose" (ngSubmit)="send()">
            <div class="arp__templates" role="group" aria-label="Modèle">
              @for (t of templates(); track t.key) {
                <button type="button" class="btn btn-sm"
                        [class.btn-primary]="template() === t.key" [class.btn-ghost]="template() !== t.key"
                        (click)="useTemplate(t)">{{ t.label }}</button>
              }
            </div>
            <label class="field-hint" for="arp-subject">À {{ email() }}</label>
            <input id="arp-subject" class="form-control" name="subject" maxlength="200"
                   placeholder="Sujet" [(ngModel)]="subject" required />
            <label class="sr-only" for="arp-body">Message</label>
            <textarea id="arp-body" class="form-control" name="body" rows="9" maxlength="8000"
                      [(ngModel)]="body" required></textarea>
            <p class="field-hint">Envoyé depuis l'adresse de Darilab ; la réponse arrive sur l'adresse de réponse configurée. Une trace reste ci-dessous.</p>
            <div class="arp__actions">
              <button type="button" class="btn btn-ghost btn-sm" (click)="composing.set(false)">Annuler</button>
              <button type="submit" class="btn btn-primary btn-sm"
                      [disabled]="busy() || !subject.trim() || !body.trim()">
                {{ busy() ? 'Envoi…' : 'Envoyer' }}
              </button>
            </div>
          </form>
        }

        <div class="arp__tags">
          @for (t of p.tags; track t) {
            <span class="arp__tag">{{ t }}
              <button type="button" [attr.aria-label]="'Retirer ' + t" (click)="removeTag(t)">
                <app-icon name="x" [size]="12" />
              </button>
            </span>
          }
          <form class="arp__tag-form" (ngSubmit)="addTag(newTag)">
            <label class="sr-only" for="arp-tag">Étiquette</label>
            <input id="arp-tag" class="form-control" name="tag" maxlength="40" list="arp-tag-list"
                   placeholder="+ étiquette" [(ngModel)]="newTag" />
            <datalist id="arp-tag-list">
              @for (s of suggestions(); track s) { <option [value]="s"></option> }
            </datalist>
          </form>
        </div>

        <h3 class="arp__h3">Rappels</h3>
        @if (openReminders().length) {
          <ul class="arp__list">
            @for (r of openReminders(); track r.id) {
              <li class="arp__reminder" [class.arp__reminder--late]="r.overdue">
                <input type="checkbox" [attr.aria-label]="'Fait : ' + r.body" (change)="toggleReminder(r.id, true)" />
                <span class="arp__date metric">{{ r.dueOn | date: 'd MMM' }}</span>
                <span class="arp__text">{{ r.body }}</span>
                <button type="button" class="arp__icon-btn" aria-label="Supprimer le rappel" (click)="deleteReminder(r.id)">
                  <app-icon name="trash-2" [size]="13" />
                </button>
              </li>
            }
          </ul>
        }
        <form class="arp__reminder-form" (ngSubmit)="addReminder()">
          <label class="sr-only" for="arp-due">Date</label>
          <input id="arp-due" class="form-control" type="date" name="due" [(ngModel)]="reminderDue" />
          <label class="sr-only" for="arp-rem">Rappel</label>
          <input id="arp-rem" class="form-control" name="rem" maxlength="500" placeholder="Rappeler pour…"
                 [(ngModel)]="reminderBody" />
          <button type="submit" class="btn btn-ghost btn-sm" [disabled]="!reminderDue || !reminderBody.trim()">Ajouter</button>
        </form>
        @if (doneReminders().length) {
          <p class="field-hint">{{ doneReminders().length }} rappel(s) fait(s).</p>
        }

        <h3 class="arp__h3">Notes</h3>
        <form class="arp__note-form" (ngSubmit)="addNote()">
          <label class="sr-only" for="arp-note">Note</label>
          <textarea id="arp-note" class="form-control" name="note" rows="2" maxlength="8000"
                    placeholder="Ce qui s'est dit, ce qui a été promis…" [(ngModel)]="note"></textarea>
          <button type="submit" class="btn btn-ghost btn-sm" [disabled]="!note.trim()">Noter</button>
        </form>
        @if (p.notes.length) {
          <ul class="arp__list arp__notes">
            @for (n of p.notes; track n.id) {
              <li [class.arp__note--mail]="n.kind === 'EMAIL'">
                <div class="arp__note-hd">
                  @if (n.kind === 'EMAIL') { <app-icon name="mail" [size]="13" /> <strong>{{ n.subject }}</strong> }
                  <span class="field-hint">{{ n.createdAt | date: 'd MMM y, HH:mm' }}@if (n.authorName) { · {{ n.authorName }} }</span>
                  @if (n.kind === 'NOTE') {
                    <button type="button" class="arp__icon-btn" aria-label="Supprimer la note" (click)="deleteNote(n.id)">
                      <app-icon name="trash-2" [size]="13" />
                    </button>
                  }
                </div>
                <p>{{ n.body }}</p>
              </li>
            }
          </ul>
        }
      } @else {
        <p class="field-hint">Chargement…</p>
      }
    </section>
  `,
  styles: `
    .arp { padding: var(--sp-4); display: flex; flex-direction: column; gap: var(--sp-2); }
    .arp__hd { display: flex; align-items: center; justify-content: space-between; gap: var(--sp-2); }
    .arp__h2 { margin: 0; font-family: var(--font-display); font-size: var(--text-lg); color: var(--ink); }
    .arp__h3 { margin: var(--sp-3) 0 0; font-size: var(--text-sm); color: var(--ink-2); text-transform: uppercase; letter-spacing: .03em; }
    .arp__tags { display: flex; flex-wrap: wrap; gap: var(--sp-1); align-items: center; }
    .arp__tag { display: inline-flex; align-items: center; gap: 2px; padding: 2px 4px 2px 10px; border-radius: 999px;
      background: var(--primary-bg, var(--hairline)); color: var(--primary); font-size: var(--text-sm); font-weight: 600; }
    .arp__tag button { background: none; border: 0; padding: 2px; color: inherit; cursor: pointer; display: inline-flex; }
    .arp__tag-form .form-control { width: 130px; min-height: 0; padding: 3px 10px; font-size: var(--text-sm); border-radius: 999px; }
    .arp__list { list-style: none; margin: 0; padding: 0; display: flex; flex-direction: column; gap: var(--sp-1); }
    .arp__reminder { display: flex; align-items: center; gap: var(--sp-2); font-size: var(--text-sm); }
    .arp__reminder--late .arp__date { color: var(--danger); font-weight: 600; }
    .arp__date { white-space: nowrap; color: var(--ink-2); }
    .arp__text { flex: 1; min-width: 0; }
    .arp__icon-btn { margin-left: auto; background: none; border: 0; color: var(--ink-3); cursor: pointer; padding: 2px; display: inline-flex; }
    .arp__icon-btn:hover { color: var(--danger); }
    .arp__reminder-form, .arp__note-form { display: flex; gap: var(--sp-1); align-items: flex-start; flex-wrap: wrap; }
    .arp__reminder-form input[type=date] { width: 150px; }
    .arp__reminder-form input[name=rem] { flex: 1; min-width: 140px; }
    .arp__reminder-form .form-control, .arp__note-form .form-control { min-height: 0; padding: 6px 10px; font-size: var(--text-sm); }
    .arp__note-form textarea { flex: 1; min-width: 180px; }
    .arp__notes li { padding: var(--sp-2) 0; border-bottom: 1px solid var(--hairline); }
    .arp__notes li:last-child { border-bottom: 0; }
    .arp__notes p { margin: 2px 0 0; white-space: pre-wrap; font-size: var(--text-sm); color: var(--ink); }
    .arp__note-hd { display: flex; align-items: center; gap: var(--sp-1); flex-wrap: wrap; }
    .arp__note--mail { border-left: 3px solid var(--primary); padding-left: var(--sp-2) !important; }
    .arp__compose { display: flex; flex-direction: column; gap: var(--sp-2); padding: var(--sp-3);
      border: 1px solid var(--hairline); border-radius: var(--radius-md, 8px); }
    .arp__templates { display: flex; gap: var(--sp-1); flex-wrap: wrap; }
    .arp__actions { display: flex; justify-content: flex-end; gap: var(--sp-2); }
  `,
})
export class AdminRelationPanelComponent implements OnInit {
  private readonly admin = inject(AdminService);
  private readonly toast = inject(ToastService);
  private readonly confirm = inject(ConfirmService);

  readonly type = input.required<RelationTarget>();
  readonly targetId = input.required<string>();
  /** Pour un compte : son adresse et son nom, qui ouvrent l'écriture d'un e-mail. */
  readonly email = input<string | null>(null);
  readonly fullName = input<string | null>(null);

  readonly panel = signal<RelationPanel | null>(null);
  readonly failed = signal(false);
  readonly busy = signal(false);
  readonly suggestions = signal<string[]>([]);
  readonly templates = signal<RelationTemplate[]>([]);
  readonly composing = signal(false);
  readonly template = signal<string | null>(null);

  readonly openReminders = computed(() => (this.panel()?.reminders ?? []).filter((r) => !r.doneAt));
  readonly doneReminders = computed(() => (this.panel()?.reminders ?? []).filter((r) => !!r.doneAt));

  newTag = '';
  note = '';
  reminderDue = '';
  reminderBody = '';
  subject = '';
  body = '';

  ngOnInit(): void {
    this.load();
    this.admin.suggestedTags().subscribe({ next: (s) => this.suggestions.set(s), error: () => undefined });
  }

  load(): void {
    this.admin.relationPanel(this.type(), this.targetId()).subscribe({
      next: (p) => {
        this.panel.set(p);
        this.failed.set(false);
      },
      error: () => this.failed.set(true),
    });
  }

  addTag(tag: string): void {
    const t = tag.trim();
    if (!t) return;
    this.admin.addRelationTag(this.type(), this.targetId(), t).subscribe(() => {
      this.newTag = '';
      this.load();
    });
  }

  removeTag(tag: string): void {
    this.admin.removeRelationTag(this.type(), this.targetId(), tag).subscribe(() => this.load());
  }

  addReminder(): void {
    if (!this.reminderDue || !this.reminderBody.trim()) return;
    this.admin
      .addRelationReminder(this.type(), this.targetId(), this.reminderDue, this.reminderBody.trim())
      .subscribe(() => {
        this.reminderDue = '';
        this.reminderBody = '';
        this.toast.success('Rappel ajouté.');
        this.load();
      });
  }

  toggleReminder(id: string, done: boolean): void {
    this.admin.setReminderDone(id, done).subscribe(() => this.load());
  }

  deleteReminder(id: string): void {
    this.admin.deleteReminder(id).subscribe(() => this.load());
  }

  addNote(): void {
    const text = this.note.trim();
    if (!text) return;
    this.admin.addRelationNote(this.type(), this.targetId(), text).subscribe(() => {
      this.note = '';
      this.load();
    });
  }

  async deleteNote(id: string): Promise<void> {
    const ok = await this.confirm.ask({
      title: 'Supprimer la note',
      message: 'La note sera définitivement retirée.',
      confirmLabel: 'Supprimer',
      danger: true,
    });
    if (!ok) return;
    this.admin.deleteRelationNote(id).subscribe(() => this.load());
  }

  openCompose(): void {
    this.composing.set(true);
    if (!this.templates().length) {
      this.admin.emailTemplates().subscribe({
        next: (t) => {
          this.templates.set(t);
          if (t.length && !this.template()) this.useTemplate(t[0]);
        },
        error: () => undefined,
      });
    }
  }

  useTemplate(t: RelationTemplate): void {
    this.template.set(t.key);
    this.subject = t.subject;
    this.body = fillTemplate(t.body, this.fullName());
  }

  send(): void {
    if (!this.subject.trim() || !this.body.trim()) return;
    this.busy.set(true);
    this.admin.sendUserEmail(this.targetId(), this.subject.trim(), this.body).subscribe({
      next: () => {
        this.busy.set(false);
        this.composing.set(false);
        this.toast.success('E-mail envoyé.');
        this.load();
      },
      error: () => this.busy.set(false),
    });
  }
}
