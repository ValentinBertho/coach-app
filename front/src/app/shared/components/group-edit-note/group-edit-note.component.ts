import {
  ChangeDetectionStrategy,
  Component,
  computed,
  input,
  output,
} from '@angular/core';
import { FormsModule } from '@angular/forms';
import { GroupEditing } from '../../../core/services/group-editing';
import { namesLabel } from '../../../core/utils/group-session';
import { IconComponent } from '../icon/icon.component';

/**
 * Dit chez qui l'enregistrement va écrire, avant qu'on clique : combien d'athlètes, à qui sont les
 * allures affichées, et qui garde sa version.
 */
@Component({
  selector: 'app-group-edit-note',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [FormsModule, IconComponent],
  template: `
    @if (editing().edit(); as e) {
      <p class="gen">
        <app-icon name="users-round" [size]="14" />
        <span>
          Séance de <strong>tout le groupe</strong> : « Enregistrer » la change pour
          <strong>{{ editing().count() }} athlète{{ editing().count() > 1 ? 's' : '' }}</strong>.
          {{ unit() }} affichées sont celles de {{ e.reference.member.name }}, chacun garde les siennes.
          @if (done()) { Déjà faite par {{ done() }} : on n'y touche pas. }
          @if (readOnly()) { Lecture seule sur {{ readOnly() }}. }
        </span>
      </p>
      @if (adapted()) {
        <label class="gen-own">
          <input type="checkbox" [ngModel]="editing().includeAdapted()" (ngModelChange)="toggle($event)" />
          <span>{{ adapted() }} {{ e.adapted.length > 1 ? 'ont leur' : 'a sa' }} propre version. Coche pour la remplacer aussi.</span>
        </label>
      }
    }
  `,
  styles: [
    `
      .gen {
        display: flex; align-items: flex-start; gap: var(--sp-2); max-width: 70ch;
        margin: var(--sp-2) 0; padding: var(--sp-2) var(--sp-3);
        border-radius: var(--radius-sm); font-size: var(--text-sm);
        background: var(--primary-wash); color: var(--primary);
      }
      .gen app-icon { flex: none; margin-top: 2px; }
      .gen-own {
        display: flex; align-items: center; gap: var(--sp-2);
        font-size: var(--text-sm); color: var(--ink-2); cursor: pointer;
      }
    `,
  ],
})
export class GroupEditNoteComponent {
  readonly editing = input.required<GroupEditing>();
  /** Ce que l'éditeur calcule pour l'athlète affiché : « Les allures », « Les charges ». */
  readonly unit = input('Les allures');
  /** La portée a changé : il y a quelque chose à enregistrer. */
  readonly changed = output<void>();

  protected readonly adapted = computed(() =>
    namesLabel(this.editing().edit()?.adapted.map((c) => c.member.name) ?? []),
  );
  protected readonly done = computed(() =>
    namesLabel(this.editing().edit()?.done.map((m) => m.name) ?? []),
  );
  protected readonly readOnly = computed(() =>
    namesLabel(this.editing().edit()?.readOnly.map((m) => m.name) ?? []),
  );

  protected toggle(on: boolean): void {
    this.editing().includeAdapted.set(on);
    this.changed.emit();
  }
}
