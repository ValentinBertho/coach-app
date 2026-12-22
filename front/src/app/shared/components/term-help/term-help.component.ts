import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { GLOSSARY, type GlossaryKey } from '../../../core/utils/glossary';

let nextId = 0;

/**
 * Le « ? » posé à côté d'un mot technique. Il ouvre sa définition au centre de l'écran : la bulle
 * native ne sort jamais d'un téléphone, se ferme en touchant ailleurs ou avec Échap.
 *
 * @example VDOT <app-term-help term="vdot" />
 */
@Component({
  selector: 'app-term-help',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <button type="button" class="th" [attr.popovertarget]="id"
            [attr.aria-label]="'Que veut dire ' + entry().title + ' ?'">?</button>
    <span class="th__pop" popover [id]="id" role="note">
      <strong>{{ entry().title }}</strong>
      <span>{{ entry().text }}</span>
      <button type="button" class="btn btn-ghost btn-sm" [attr.popovertarget]="id" popovertargetaction="hide">Compris</button>
    </span>
  `,
  styles: [`
    :host { display: inline-flex; vertical-align: middle; }
    .th {
      position: relative; display: inline-flex; align-items: center; justify-content: center; width: 18px; height: 18px; padding: 0; cursor: pointer;
      border: 1px solid var(--ink-3); border-radius: 50%; background: none; color: var(--ink-3);
      font-family: inherit; font-size: 11px; font-weight: 700; line-height: 1; letter-spacing: 0;
    }
    /* Le rond reste discret, la cible reste au doigt. */
    .th::after { content: ''; position: absolute; inset: -13px; }
    .th:hover { color: var(--primary); border-color: var(--primary); }
    .th__pop:popover-open {
      display: flex; flex-direction: column; align-items: flex-start; gap: var(--sp-2);
      max-width: min(24rem, calc(100vw - 2 * var(--sp-4))); margin: auto; padding: var(--sp-4);
      border: 1px solid var(--hairline); border-radius: var(--radius-lg); box-shadow: var(--shadow-lg);
      background: var(--paper); color: var(--ink-2);
      font-size: var(--text-md); font-weight: 400; line-height: 1.5;
      text-align: left; text-transform: none; letter-spacing: normal; white-space: normal;
    }
    .th__pop::backdrop { background: rgba(8, 16, 18, 0.35); }
    .th__pop strong { color: var(--ink); }
    .th__pop .btn { align-self: flex-end; min-height: 44px; }
    @supports not selector(:popover-open) { :host { display: none; } }
  `],
})
export class TermHelpComponent {
  readonly term = input.required<GlossaryKey>();
  protected readonly entry = computed(() => GLOSSARY[this.term()]);
  protected readonly id = `term-help-${nextId++}`;
}
