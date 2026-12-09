import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  signal,
  untracked,
} from '@angular/core';
import { Router } from '@angular/router';
import { Announcement, AnnouncementService } from '../../../core/services/announcement.service';
import { AuthService } from '../../../core/services/auth.service';
import { IconComponent } from '../icon/icon.component';

/**
 * Bandeau d'annonce publié depuis le back-office (nouveauté, maintenance prévue).
 *
 * <p>Une seule annonce, la plus récente, que chacun peut fermer pour de bon. Pas pour les
 * administrateurs (ils les écrivent), ni en session empruntée (l'administrateur verrait ce que
 * le compte voit et le marquerait « vu » à sa place), ni dans un espace d'essai (son propre
 * bandeau occupe déjà le haut de l'écran).</p>
 */
@Component({
  selector: 'app-announcement-banner',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [IconComponent],
  template: `
    @if (announcement(); as a) {
      @if (a.kind === 'NPS') {
        <div class="ann ann--nps" role="region" aria-label="Question de l'équipe" data-testid="nps-banner">
          <app-icon name="message-square" [size]="16" />
          <div class="ann__txt">
            @if (npsStep() === 'thanks') {
              <strong>Merci pour ta réponse !</strong>
            } @else {
              <strong>{{ a.title }}</strong>
              @if (a.body) {
                <span>{{ a.body }}</span>
              }
              <div class="nps" role="group" aria-label="Ta note, de 0 à 10">
                @for (n of scale; track n) {
                  <button type="button" class="nps__n" [class.is-on]="npsScore() === n"
                          [attr.aria-pressed]="npsScore() === n" (click)="pick(a, n)">{{ n }}</button>
                }
              </div>
              <div class="nps__legend"><span>Pas du tout</span><span>Sans hésiter</span></div>
              @if (npsStep() === 'comment') {
                <form class="nps__comment" (submit)="$event.preventDefault(); sendComment(a)">
                  <label class="sr-only" for="nps-comment">Un mot sur ta note</label>
                  <input id="nps-comment" type="text" maxlength="2000" [value]="npsComment()"
                         (input)="npsComment.set($any($event.target).value)"
                         placeholder="Un mot pour expliquer ta note ? (facultatif)" />
                  <button type="submit" class="ann__link">Envoyer</button>
                </form>
              }
            }
          </div>
          <button type="button" class="ann__close" aria-label="Fermer la question" (click)="closeNps(a)">
            <app-icon name="x" [size]="16" />
          </button>
        </div>
      } @else {
      <div class="ann" role="status" data-testid="announcement-banner">
        <app-icon name="megaphone" [size]="16" />
        <div class="ann__txt">
          <strong>{{ a.title }}</strong>
          @if (a.body) {
            <span>{{ a.body }}</span>
          }
        </div>
        @if (a.linkUrl) {
          <button type="button" class="ann__link" (click)="follow(a)">
            {{ a.linkLabel || 'En savoir plus' }}
          </button>
        }
        <button type="button" class="ann__close" aria-label="Fermer l'annonce" (click)="dismiss(a)">
          <app-icon name="x" [size]="16" />
        </button>
      </div>
      }
    }
  `,
  styles: [
    `
      .ann {
        display: flex;
        align-items: center;
        gap: var(--sp-3);
        padding: var(--sp-2) var(--sp-3);
        padding-top: max(var(--sp-2), var(--safe-top, 0px));
        background: var(--info-bg);
        color: var(--info-text);
        font-size: var(--text-sm);
        border-bottom: 1px solid var(--hairline);
      }
      .ann__txt {
        flex: 1;
        min-width: 0;
        display: flex;
        flex-direction: column;
      }
      .ann__link {
        min-height: 36px;
        padding: 0 var(--sp-3);
        border: 1px solid currentColor;
        border-radius: var(--radius-full);
        background: transparent;
        color: inherit;
        font: inherit;
        font-weight: 700;
        cursor: pointer;
        white-space: nowrap;
      }
      .ann__close {
        display: inline-flex;
        align-items: center;
        justify-content: center;
        width: 36px;
        height: 36px;
        border: 0;
        border-radius: var(--radius-full);
        background: transparent;
        color: inherit;
        cursor: pointer;
      }
      .ann--nps {
        align-items: flex-start;
      }
      @media (max-width: 480px) {
        .ann--nps > app-icon {
          display: none;
        }
      }
      /* Les 11 notes sur une seule ligne, même sur un téléphone : une échelle coupée en deux se
         lit comme deux questions. */
      .nps {
        display: grid;
        grid-template-columns: repeat(11, minmax(0, 1fr));
        gap: 4px;
        max-width: 440px;
        margin-top: var(--sp-2);
      }
      .nps__n {
        min-width: 0;
        padding: 0;
        min-height: 36px;
        border: 1px solid color-mix(in srgb, currentColor 35%, transparent);
        border-radius: var(--radius-sm, 6px);
        background: var(--surface, #fff);
        color: var(--text);
        font: inherit;
        font-weight: 700;
        cursor: pointer;
      }
      .nps__n:hover,
      .nps__n.is-on {
        background: var(--primary);
        border-color: var(--primary);
        color: var(--on-primary, #fff);
      }
      .nps__legend {
        display: flex;
        justify-content: space-between;
        max-width: 440px;
        font-size: var(--text-xs);
        opacity: 0.8;
        margin-top: 2px;
      }
      .nps__comment {
        display: flex;
        gap: var(--sp-2);
        margin-top: var(--sp-2);
        max-width: 560px;
      }
      .nps__comment input {
        flex: 1;
        min-width: 0;
        min-height: 36px;
        padding: 0 var(--sp-3);
        border: 1px solid var(--hairline);
        border-radius: var(--radius-full);
        font: inherit;
        background: var(--surface, #fff);
        color: var(--text);
      }
      .ann__close:hover {
        background: color-mix(in srgb, currentColor 12%, transparent);
      }
    `,
  ],
})
export class AnnouncementBannerComponent {
  private readonly auth = inject(AuthService);
  private readonly service = inject(AnnouncementService);
  private readonly router = inject(Router);

  readonly announcement = signal<Announcement | null>(null);

  /** Bandeau NPS : note choisie, puis mot facultatif, puis remerciement. */
  readonly scale = [0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10];
  readonly npsScore = signal<number | null>(null);
  readonly npsStep = signal<'score' | 'comment' | 'thanks'>('score');
  readonly npsComment = signal('');

  /** Le compte à qui montrer une annonce, ou `null` quand il n'y a personne à qui la montrer. */
  private readonly audienceUserId = computed(() => {
    const user = this.auth.currentUser();
    if (!user || !this.auth.isAuthenticated()) return null;
    if (user.role === 'PLATFORM_ADMIN' || this.auth.isImpersonating() || this.auth.isTrial()) return null;
    return user.id;
  });

  constructor() {
    let loadedFor: string | null = null;
    effect(() => {
      const userId = this.audienceUserId();
      untracked(() => {
        if (userId === loadedFor) return;
        loadedFor = userId;
        this.announcement.set(null);
        if (userId) this.load();
      });
    });
  }

  private load(): void {
    this.service.current().subscribe({
      next: (a) => {
        this.announcement.set(a);
        if (a) this.service.mark(a.id, 'seen').subscribe({ error: () => undefined });
      },
      // Une annonce qui ne charge pas ne vaut pas un message d'erreur : on n'affiche rien.
      error: () => this.announcement.set(null),
    });
  }

  follow(a: Announcement): void {
    this.service.mark(a.id, 'click').subscribe({ error: () => undefined });
    const url = a.linkUrl;
    if (!url) return;
    if (url.startsWith('/')) {
      void this.router.navigateByUrl(url);
    } else if (url.startsWith('https://')) {
      window.open(url, '_blank', 'noopener');
    }
  }

  /** La note part tout de suite : un visiteur qui s'arrête là a quand même répondu. */
  pick(a: Announcement, score: number): void {
    this.npsScore.set(score);
    this.npsStep.set('comment');
    this.service.answer(a.id, score).subscribe({ error: () => undefined });
  }

  sendComment(a: Announcement): void {
    const score = this.npsScore();
    if (score === null) return;
    const comment = this.npsComment().trim();
    if (comment) this.service.answer(a.id, score, comment).subscribe({ error: () => undefined });
    this.thank();
  }

  /** Fermer après avoir noté vaut « pas de commentaire » ; avant, c'est un refus de répondre. */
  closeNps(a: Announcement): void {
    if (this.npsScore() === null) {
      this.dismiss(a);
    } else {
      this.announcement.set(null);
    }
  }

  private thank(): void {
    this.npsStep.set('thanks');
    setTimeout(() => this.announcement.set(null), 2500);
  }

  dismiss(a: Announcement): void {
    this.announcement.set(null);
    this.service.mark(a.id, 'dismiss').subscribe({ error: () => undefined });
  }
}
