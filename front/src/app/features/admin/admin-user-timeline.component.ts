import { DatePipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, OnInit, computed, inject, input, signal } from '@angular/core';
import { TimelineItem, TimelineKind } from '../../core/models/admin.model';
import { AdminService } from '../../core/services/admin.service';
import { IconComponent } from '../../shared/components/icon/icon.component';

const ICONS: Record<TimelineKind, string> = {
  SIGNUP: 'user',
  SEEN: 'eye',
  MILESTONE: 'flag',
  WATCH: 'watch',
  MAIL: 'inbox',
  AUDIT: 'shield-check',
  NOTE: 'file-text',
  ADMIN_MAIL: 'mail',
  FEEDBACK: 'message-square',
};

/**
 * Fil de vie d'un compte : inscription, premiers pas (premier athlète, première séance, premier
 * retour), montres, e-mails reçus, notes et e-mails de l'équipe, gestes consignés. De quoi
 * comprendre un compte avant de l'appeler.
 */
@Component({
  selector: 'app-admin-user-timeline',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [DatePipe, IconComponent],
  template: `
    <section class="card aut" data-testid="user-timeline">
      <header class="aut__hd">
        <h2 class="aut__h2">Fil de vie</h2>
        @if (items().length > limit()) {
          <button type="button" class="btn btn-ghost btn-sm" (click)="limit.set(items().length)">Tout afficher ({{ items().length }})</button>
        }
      </header>
      @if (failed()) {
        <p class="field-hint">Le fil n'a pas pu être chargé.</p>
      } @else if (loading()) {
        <p class="field-hint">Chargement…</p>
      } @else if (visible().length) {
        <ol class="aut__list">
          @for (i of visible(); track $index) {
            <li [attr.data-kind]="i.kind">
              <span class="aut__icon"><app-icon [name]="icon(i.kind)" [size]="13" /></span>
              <div class="aut__body">
                <strong>{{ i.title }}</strong>
                @if (i.detail) { <span class="field-hint">{{ i.detail }}</span> }
              </div>
              <time class="aut__at metric">{{ i.at | date: 'd MMM y, HH:mm' }}</time>
            </li>
          }
        </ol>
      } @else {
        <p class="field-hint">Rien à raconter pour l'instant.</p>
      }
    </section>
  `,
  styles: `
    .aut { padding: var(--sp-4); }
    .aut__hd { display: flex; align-items: center; justify-content: space-between; gap: var(--sp-2); margin-bottom: var(--sp-2); }
    .aut__h2 { margin: 0; font-family: var(--font-display); font-size: var(--text-lg); color: var(--ink); }
    .aut__list { list-style: none; margin: 0; padding: 0; position: relative; }
    .aut__list::before { content: ''; position: absolute; left: 12px; top: 6px; bottom: 6px; width: 1px; background: var(--hairline); }
    .aut__list li { display: flex; gap: var(--sp-3); align-items: flex-start; padding: 6px 0; position: relative; }
    .aut__icon { flex-shrink: 0; width: 25px; height: 25px; border-radius: 50%; display: inline-flex; align-items: center;
      justify-content: center; background: var(--surface, #fff); border: 1px solid var(--hairline); color: var(--ink-3); z-index: 1; }
    li[data-kind='MILESTONE'] .aut__icon, li[data-kind='SIGNUP'] .aut__icon { color: var(--success); border-color: var(--success); }
    li[data-kind='ADMIN_MAIL'] .aut__icon, li[data-kind='NOTE'] .aut__icon { color: var(--primary); border-color: var(--primary); }
    .aut__body { flex: 1; min-width: 0; display: flex; flex-direction: column; font-size: var(--text-sm); }
    .aut__body strong { color: var(--ink); font-weight: 600; }
    .aut__body .field-hint { overflow-wrap: anywhere; }
    .aut__at { flex-shrink: 0; font-size: var(--text-xs); color: var(--ink-3); padding-top: 3px; }
  `,
})
export class AdminUserTimelineComponent implements OnInit {
  private readonly admin = inject(AdminService);
  readonly userId = input.required<string>();

  readonly items = signal<TimelineItem[]>([]);
  readonly loading = signal(true);
  readonly failed = signal(false);
  readonly limit = signal(15);
  readonly visible = computed(() => this.items().slice(0, this.limit()));

  ngOnInit(): void {
    this.admin.userTimeline(this.userId()).subscribe({
      next: (i) => {
        this.items.set(Array.isArray(i) ? i : []);
        this.loading.set(false);
      },
      error: () => {
        this.failed.set(true);
        this.loading.set(false);
      },
    });
  }

  icon(kind: TimelineKind): string {
    return ICONS[kind] ?? 'circle';
  }
}
