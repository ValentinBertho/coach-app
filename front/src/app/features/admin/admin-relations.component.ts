import { DatePipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, OnInit, computed, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import {
  ClubHealth,
  RelationReminder,
  RelationTagCount,
  RelationTagged,
} from '../../core/models/admin.model';
import { AdminService } from '../../core/services/admin.service';
import { IconComponent } from '../../shared/components/icon/icon.component';

/**
 * Relation client : les rappels à faire, la santé de chaque club du plus fragile au plus solide,
 * et les comptes ou clubs rangés par étiquette. La page qu'on ouvre pour savoir qui appeler.
 */
@Component({
  selector: 'app-admin-relations',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [DatePipe, RouterLink, IconComponent],
  template: `
    <section class="page-header">
      <div>
        <h1 class="display-sm">Relation client</h1>
        <p class="subtitle">Qui appeler, quel club décroche, et qui porte quelle étiquette.</p>
      </div>
    </section>

    <div class="are-two">
      <section class="card are-block">
        <h2 class="are-h2">Rappels</h2>
        @if (remindersFailed()) {
          <p class="field-hint">Les rappels n'ont pas pu être chargés.</p>
        } @else if (reminders().length) {
          <ul class="are-list">
            @for (r of reminders(); track r.id) {
              <li [class.are-late]="r.overdue">
                <input type="checkbox" [attr.aria-label]="'Fait : ' + r.body" (change)="done(r)" />
                <span class="are-date metric">{{ r.dueOn | date: 'd MMM' }}</span>
                <div class="are-main">
                  <a [routerLink]="link(r.targetType, r.targetId)">{{ r.targetLabel || 'Supprimé' }}</a>
                  <span class="field-hint">{{ r.body }}</span>
                </div>
              </li>
            }
          </ul>
        } @else {
          <p class="field-hint">Aucun rappel en cours. On en pose un depuis la fiche d'un compte ou d'un club.</p>
        }
      </section>

      <section class="card are-block">
        <h2 class="are-h2">Étiquettes</h2>
        @if (tags().length) {
          <div class="are-chips">
            @for (t of tags(); track t.tag) {
              <button type="button" class="btn btn-sm" [class.btn-primary]="tag() === t.tag"
                      [class.btn-ghost]="tag() !== t.tag" (click)="pickTag(t.tag)">
                {{ t.tag }} <span class="are-count">{{ t.count }}</span>
              </button>
            }
          </div>
          @if (tag()) {
            <ul class="are-list">
              @for (x of tagged(); track x.targetType + x.targetId) {
                <li>
                  <app-icon [name]="x.targetType === 'CLUB' ? 'building-2' : 'user'" [size]="14" />
                  <div class="are-main">
                    <a [routerLink]="link(x.targetType, x.targetId)">{{ x.label }}</a>
                    <span class="field-hint">{{ x.detail }} · {{ x.tags.join(', ') }}</span>
                  </div>
                </li>
              }
            </ul>
          }
        } @else {
          <p class="field-hint">Aucune étiquette posée. « pilote », « bêta », « à relancer » se posent depuis les fiches.</p>
        }
      </section>
    </div>

    <section class="card are-block">
      <header class="are-hd">
        <h2 class="are-h2">Santé des clubs</h2>
        <div class="are-legend field-hint">
          Coach présent /30 · athlètes actifs /25 · plan de la semaine /25 · retours /20
        </div>
      </header>
      @if (healthFailed()) {
        <p class="field-hint">Le score des clubs n'a pas pu être calculé.</p>
      } @else if (health() === null) {
        <p class="field-hint">Calcul…</p>
      } @else {
        <div class="are-filters" role="group" aria-label="Filtrer">
          @for (f of levels; track f.value) {
            <button type="button" class="btn btn-sm" [class.btn-primary]="level() === f.value"
                    [class.btn-ghost]="level() !== f.value" (click)="level.set(f.value)">
              {{ f.label }} <span class="are-count">{{ countLevel(f.value) }}</span>
            </button>
          }
        </div>
        <div class="table-wrap">
          <table class="data-table">
            <thead>
              <tr><th>Club</th><th>Score</th><th>Coach présent</th><th>Athlètes actifs</th><th>Plan de la semaine</th><th>Retours</th><th>Offre</th></tr>
            </thead>
            <tbody>
              @for (c of filteredHealth(); track c.clubId) {
                <tr>
                  <td>
                    <a [routerLink]="['/admin/clubs', c.clubId]" class="are-club">{{ c.name }}</a>
                    @for (t of c.tags; track t) { <span class="badge badge-neutral are-tag">{{ t }}</span> }
                  </td>
                  <td>
                    <span class="are-score" [attr.data-level]="c.level">{{ c.score }}</span>
                    <span class="field-hint">{{ c.levelLabel }}</span>
                  </td>
                  @for (p of c.parts; track p.key) {
                    <td [title]="p.detail">
                      <span class="are-bar"><span [style.width.%]="p.max ? (p.points * 100) / p.max : 0"></span></span>
                      <span class="field-hint">{{ p.detail }}</span>
                    </td>
                  }
                  <td>{{ c.offer }}</td>
                </tr>
              }
            </tbody>
          </table>
        </div>
      }
    </section>
  `,
  styles: `
    .page-header { margin-bottom: var(--sp-4); }
    .are-two { display: grid; grid-template-columns: repeat(auto-fit, minmax(320px, 1fr)); gap: var(--sp-4); margin-bottom: var(--sp-4); }
    .are-block { padding: var(--sp-4); }
    .are-hd { display: flex; align-items: baseline; justify-content: space-between; gap: var(--sp-3); flex-wrap: wrap; }
    .are-h2 { margin: 0 0 var(--sp-3); font-family: var(--font-display); font-size: var(--text-lg); color: var(--ink); }
    .are-list { list-style: none; margin: 0; padding: 0; }
    .are-list li { display: flex; align-items: flex-start; gap: var(--sp-2); padding: var(--sp-2) 0; border-bottom: 1px solid var(--hairline); }
    .are-list li:last-child { border-bottom: 0; }
    .are-date { white-space: nowrap; font-size: var(--text-sm); color: var(--ink-2); min-width: 52px; }
    .are-late .are-date { color: var(--danger); font-weight: 600; }
    .are-main { display: flex; flex-direction: column; min-width: 0; }
    .are-main a, .are-club { font-weight: 600; color: var(--ink); text-decoration: none; }
    .are-main a:hover, .are-club:hover { color: var(--primary); }
    .are-chips, .are-filters { display: flex; flex-wrap: wrap; gap: var(--sp-1); margin-bottom: var(--sp-3); }
    .are-count { opacity: .7; margin-left: 4px; font-variant-numeric: tabular-nums; }
    .are-tag { margin-left: 4px; }
    .are-score { display: inline-block; min-width: 36px; padding: 2px 8px; border-radius: 999px; text-align: center;
      font-weight: 700; font-variant-numeric: tabular-nums; background: var(--hairline); color: var(--ink); margin-right: 6px; }
    .are-score[data-level='GOOD'] { background: var(--success-bg); color: var(--success-text, var(--success)); }
    .are-score[data-level='WATCH'] { background: var(--warning-bg); color: var(--warning-text, var(--warning)); }
    .are-score[data-level='RISK'] { background: var(--danger-bg); color: var(--danger-text, var(--danger)); }
    .are-bar { display: block; width: 90px; height: 6px; border-radius: 3px; background: var(--hairline); overflow: hidden; margin-bottom: 2px; }
    .are-bar span { display: block; height: 100%; background: var(--primary); }
    td .field-hint { display: block; font-size: var(--text-xs); }
  `,
})
export class AdminRelationsComponent implements OnInit {
  private readonly admin = inject(AdminService);

  readonly reminders = signal<RelationReminder[]>([]);
  readonly remindersFailed = signal(false);
  readonly tags = signal<RelationTagCount[]>([]);
  readonly tag = signal<string | null>(null);
  readonly tagged = signal<RelationTagged[]>([]);
  readonly health = signal<ClubHealth[] | null>(null);
  readonly healthFailed = signal(false);
  readonly level = signal<'ALL' | ClubHealth['level']>('ALL');

  readonly levels: { value: 'ALL' | ClubHealth['level']; label: string }[] = [
    { value: 'ALL', label: 'Tous' },
    { value: 'RISK', label: 'Décrochent' },
    { value: 'WATCH', label: 'À surveiller' },
    { value: 'GOOD', label: 'En forme' },
    { value: 'EMPTY', label: 'Sans athlète' },
  ];

  readonly filteredHealth = computed(() => {
    const list = this.health() ?? [];
    const l = this.level();
    return l === 'ALL' ? list : list.filter((c) => c.level === l);
  });

  ngOnInit(): void {
    this.loadReminders();
    this.admin.relationTags().subscribe({ next: (t) => this.tags.set(t), error: () => undefined });
    this.admin.clubsHealth().subscribe({
      next: (h) => this.health.set(h),
      error: () => this.healthFailed.set(true),
    });
  }

  private loadReminders(): void {
    this.admin.openReminders().subscribe({
      next: (r) => this.reminders.set(r),
      error: () => this.remindersFailed.set(true),
    });
  }

  done(r: RelationReminder): void {
    this.admin.setReminderDone(r.id, true).subscribe(() => this.loadReminders());
  }

  pickTag(tag: string): void {
    if (this.tag() === tag) {
      this.tag.set(null);
      return;
    }
    this.tag.set(tag);
    this.admin.tagged(tag).subscribe({ next: (t) => this.tagged.set(t), error: () => this.tagged.set([]) });
  }

  countLevel(level: 'ALL' | ClubHealth['level']): number {
    const list = this.health() ?? [];
    return level === 'ALL' ? list.length : list.filter((c) => c.level === level).length;
  }

  link(type: 'USER' | 'CLUB', id: string): string[] {
    return [type === 'CLUB' ? '/admin/clubs' : '/admin/users', id];
  }
}
