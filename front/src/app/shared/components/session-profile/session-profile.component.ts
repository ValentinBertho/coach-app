import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { ProfileSegment, profileDurationLabel } from './session-profile.model';

/** Hauteur relative de chaque intensité : une récupération reste visible, le VO₂ touche le haut. */
const HEIGHT: Record<ProfileSegment['level'], number> = { 1: 0.28, 2: 0.45, 3: 0.62, 4: 0.8, 5: 1 };
const NAMES: Record<ProfileSegment['level'], string> = {
  1: 'récupération', 2: 'endurance', 3: 'tempo', 4: 'seuil', 5: 'VO₂',
};

/**
 * Profil de séance : la forme de la séance d'un coup d'œil, comme un profil d'étape.
 * Largeur = durée, hauteur et couleur = intensité (couleurs de zone Z1…Z5 du thème).
 *
 * C'est la signature de l'espace athlète : la même forme sur « Aujourd'hui », le détail de la
 * séance et le retour, pour que l'athlète reconnaisse sa séance avant d'en lire les chiffres.
 *
 * @example <app-session-profile [segments]="segs" />
 */
@Component({
  selector: 'app-session-profile',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (bars().length) {
      <figure class="sp" [class.sp--compact]="compact()" role="img" [attr.aria-label]="ariaLabel()">
        <svg class="sp__svg" viewBox="0 0 1000 100" preserveAspectRatio="none" aria-hidden="true">
          @for (b of bars(); track $index) {
            <rect [attr.x]="b.x" [attr.y]="100 - b.h" [attr.width]="b.w" [attr.height]="b.h"
                  [attr.fill]="'var(--zone-' + b.level + ')'" rx="3" />
          }
        </svg>
        @if (!compact()) {
          <figcaption class="sp__axis" aria-hidden="true">
            <span>0</span><span>{{ totalLabel() }}</span>
          </figcaption>
        }
      </figure>
    }
  `,
  styles: [`
    :host { display: block; }
    .sp { margin: 0; }
    .sp__svg { display: block; width: 100%; height: var(--profile-h, 64px); }
    .sp--compact .sp__svg { height: var(--profile-h, 28px); }
    .sp__axis {
      display: flex; justify-content: space-between; margin-top: 4px;
      font-family: var(--font-data); font-variant-numeric: tabular-nums;
      font-size: var(--text-2xs, 11px); color: currentColor; opacity: 0.7;
    }
  `],
})
export class SessionProfileComponent {
  readonly segments = input.required<readonly ProfileSegment[]>();
  /** Version basse sans axe (listes, calendrier). */
  readonly compact = input(false);

  protected readonly total = computed(() => this.segments().reduce((s, x) => s + x.durationS, 0));

  protected readonly bars = computed(() => {
    const segs = this.segments();
    const total = this.total();
    if (!segs.length || total <= 0) return [];
    // Un filet de 4 unités sépare deux marches ; une marche trop courte garde une largeur lisible.
    const gap = segs.length > 1 ? 4 : 0;
    const usable = 1000 - gap * (segs.length - 1);
    let x = 0;
    return segs.map((s) => {
      const w = Math.max(3, (s.durationS / total) * usable);
      const bar = { x, w, h: HEIGHT[s.level] * 100, level: s.level };
      x += w + gap;
      return bar;
    });
  });

  /**
   * Durée à écrire au bout de l'axe quand l'écran en affiche déjà une (celle du coach) : deux
   * durées différentes à trois centimètres l'une de l'autre feraient douter des deux.
   */
  readonly durationLabel = input<string>('');

  protected readonly totalLabel = computed(
    () => this.durationLabel().replace(/^≈\s*/, '') || profileDurationLabel(this.total()),
  );

  protected readonly ariaLabel = computed(() => {
    const segs = this.segments();
    if (!segs.length) return '';
    const peak = Math.max(...segs.map((s) => s.level)) as ProfileSegment['level'];
    const hard = segs.filter((s) => s.level >= 4).length;
    const reps = hard > 1 ? `, ${hard} efforts` : '';
    return `Profil de la séance : environ ${this.totalLabel()}${reps}, intensité maximale ${NAMES[peak]}.`;
  });
}
