import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';
import { SESSION_COLORS } from '../../../core/utils/session-color';
import { IconComponent } from '../icon/icon.component';

/**
 * Rangée de pastilles de couleur pour une séance. La première, « Auto », rend la couleur du
 * type : un coach qui essaie une couleur doit pouvoir revenir en arrière sans se souvenir de ce
 * qu'il y avait avant.
 */
@Component({
  selector: 'app-color-swatches',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [IconComponent],
  template: `
    <div class="sw" role="radiogroup" [attr.aria-label]="label()">
      <button type="button" class="sw__dot sw__dot--auto" role="radio"
              [class.on]="!value()" [attr.aria-checked]="!value()"
              title="Couleur du type de séance" (click)="picked.emit(null)">
        <app-icon name="ban" [size]="12" />
      </button>
      @for (c of colors; track c.value) {
        <button type="button" class="sw__dot" role="radio" [style.background]="c.value"
                [class.on]="value() === c.value" [attr.aria-checked]="value() === c.value"
                [title]="c.label" [attr.aria-label]="c.label" (click)="picked.emit(c.value)"></button>
      }
    </div>
  `,
  styles: [
    `
      .sw { display: flex; flex-wrap: wrap; gap: 6px; }
      .sw__dot {
        width: 22px; height: 22px; border-radius: 50%; padding: 0; cursor: pointer;
        border: 2px solid transparent; box-shadow: 0 0 0 1px var(--hairline);
        display: inline-flex; align-items: center; justify-content: center;
      }
      .sw__dot--auto { background: var(--paper); color: var(--ink-3); }
      .sw__dot.on { border-color: var(--paper); box-shadow: 0 0 0 2px var(--ink); }
      .sw__dot:focus-visible { outline: 2px solid var(--primary); outline-offset: 2px; }
    `,
  ],
})
export class ColorSwatchesComponent {
  readonly value = input<string | null | undefined>(null);
  readonly label = input('Couleur de la séance');
  readonly picked = output<string | null>();
  protected readonly colors = SESSION_COLORS;
}
