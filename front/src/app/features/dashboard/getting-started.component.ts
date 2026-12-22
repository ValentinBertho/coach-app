import { ChangeDetectionStrategy, Component, input } from '@angular/core';
import { RouterLink } from '@angular/router';
import { GettingStarted } from '../../core/services/coach-dashboard.service';
import { IconComponent } from '../../shared/components/icon/icon.component';

/** « Trois étapes pour démarrer » : affiché jusqu'à la première séance qui porte une allure. */
@Component({
  selector: 'app-getting-started',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [IconComponent, RouterLink],
  template: `
    <section class="first-run" aria-labelledby="first-run-title">
      <div class="card first-run__intro">
        <h2 id="first-run-title">Trois étapes pour démarrer</h2>
        <p class="field-hint">Au bout, ton athlète reçoit une séance avec ses allures à lui.</p>
      </div>

      <ol class="first-run__steps">
        <li class="card first-run__step" [class.is-done]="g().athleteId">
          <span class="first-run__num" aria-hidden="true">
            @if (g().athleteId) { <app-icon name="check" [size]="18" /> } @else { 1 }
          </span>
          <div class="first-run__body">
            <strong>Crée ton premier athlète</strong>
            @if (g().athleteId) { <p class="field-hint">Fait.</p> }
            @else { <p class="field-hint">Son nom, son e-mail et un chrono récent suffisent.</p> }
          </div>
          @if (!g().athleteId) { <a class="btn btn-primary" routerLink="/app/athletes/new">Créer un athlète</a> }
        </li>

        <li class="card first-run__step" [class.is-done]="g().reference">
          <span class="first-run__num" aria-hidden="true">
            @if (g().reference) { <app-icon name="check" [size]="18" /> } @else { 2 }
          </span>
          <div class="first-run__body">
            <strong>{{ g().athleteName ? 'Donne à ' + g().athleteName : 'Donne-lui' }} un chrono ou une VMA</strong>
            @if (g().reference) { <p class="field-hint">Fait.</p> }
            @else { <p class="field-hint">Ses allures en découlent, y compris sur les séances déjà planifiées.</p> }
          </div>
          @if (g().athleteId && !g().reference) {
            <a class="btn btn-primary" [routerLink]="['/app/athletes', g().athleteId, 'tests']">Ajouter un chrono</a>
          }
        </li>

        <li class="card first-run__step" [class.is-done]="g().sessionPlanned">
          <span class="first-run__num" aria-hidden="true">
            @if (g().sessionPlanned) { <app-icon name="check" [size]="18" /> } @else { 3 }
          </span>
          <div class="first-run__body">
            <strong>Planifie sa première séance</strong>
            @if (g().sessionPlanned) { <p class="field-hint">Fait.</p> }
            @else { <p class="field-hint">Glisse une séance de la bibliothèque sur un jour du calendrier.</p> }
          </div>
          @if (g().athleteId && !g().sessionPlanned) {
            <a class="btn" [class.btn-primary]="g().reference" [class.btn-ghost]="!g().reference"
               [routerLink]="['/app/athletes', g().athleteId, 'programme']">Ouvrir son calendrier</a>
          }
        </li>
      </ol>
    </section>
  `,
  styles: [`
    .first-run { display: flex; flex-direction: column; gap: var(--sp-4); margin-bottom: var(--sp-6); }
    .first-run__intro h2 { margin: 0 0 var(--sp-2); }
    .first-run__steps { list-style: none; margin: 0; padding: 0; display: flex; flex-direction: column; gap: var(--sp-3); }
    .first-run__step { display: flex; align-items: center; gap: var(--sp-4); }
    .first-run__num {
      flex-shrink: 0; width: 36px; height: 36px; border-radius: 50%;
      display: inline-flex; align-items: center; justify-content: center;
      background: var(--primary); color: var(--on-primary);
      font-family: var(--font-data); font-weight: 800; font-size: var(--text-lg);
    }
    .first-run__step.is-done .first-run__num { background: var(--success); }
    .first-run__step.is-done strong { color: var(--ink-3); }
    .first-run__body { flex: 1; min-width: 0; display: flex; flex-direction: column; gap: 2px; }
    .first-run__body p { margin: 0; }
    .first-run__step .btn { flex-shrink: 0; }

    @media (max-width: 640px) {
      .first-run__step { flex-wrap: wrap; }
      .first-run__step .btn { width: 100%; }
    }
  `],
})
export class GettingStartedComponent {
  readonly g = input.required<GettingStarted>();
}
