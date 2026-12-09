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

  dismiss(a: Announcement): void {
    this.announcement.set(null);
    this.service.mark(a.id, 'dismiss').subscribe({ error: () => undefined });
  }
}
