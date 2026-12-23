import { DatePipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, OnInit, computed, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { AuthService } from '../../core/services/auth.service';
import { ConfirmService } from '../../core/services/confirm.service';
import { ConversationService } from '../../core/services/conversation.service';
import {
  AthleteAccount, CoachingRequest, CoachingRequestService,
} from '../../core/services/coaching-request.service';
import { ToastService } from '../../core/services/toast.service';
import { IconComponent } from '../../shared/components/icon/icon.component';

/**
 * « Mes demandes », côté athlète.
 *
 * <p>Un athlète qui a envoyé une demande attend. Cet écran existe pour que l'attente soit lisible :
 * où en est chaque demande, jusqu'à quand elle court, et ce qu'on attend de lui — car il peut y
 * avoir une question à laquelle il n'a pas encore répondu, et c'est alors <b>lui</b> qui bloque.</p>
 *
 * <p>Les états sont distingués jusqu'au bout : « retirée » et « sans réponse » ne portent pas la
 * couleur d'un refus. Dire à quelqu'un qu'il a été refusé quand personne n'a répondu est faux, et
 * ce genre de faux décourage durablement.</p>
 */
@Component({
  selector: 'app-my-requests',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [DatePipe, RouterLink, IconComponent],
  template: `
    <header class="page-head">
      <div>
        <h1 class="display-sm">Mon coach</h1>
        <p class="field-hint">
          Trouver un coach, suivre vos demandes. En attendant, votre calendrier, votre montre et
          vos progrès sont déjà à vous.
        </p>
      </div>
      <!-- Secondaire tant qu'une demande est en route : le geste attendu est ailleurs sur l'écran. -->
      <a routerLink="/coachs" class="btn btn-sm" [class.btn-primary]="!waiting()"
         [class.btn-ghost]="waiting()">{{ waiting() ? 'Voir les coachs' : 'Trouver un coach' }}</a>
    </header>

    <!-- Les fils des coachs passés : lisibles, en lecture seule. Sans ce lien, un athlète revenu
         dans son espace personnel n'aurait aucun chemin vers ses anciens échanges. -->
    @if (!hasCoach() && hasPastThreads()) {
      <a routerLink="/athlete/messages" class="card mr-past">
        <app-icon name="message-square" [size]="18" />
        <span>Relire mes échanges avec mes anciens coachs</span>
        <app-icon name="chevron-right" [size]="16" />
      </a>
    }

    <!-- La sortie. Placée ici parce que c'est l'écran où l'athlète gère sa relation, et parce
         qu'une porte de sortie qu'on ne trouve pas n'est pas une porte de sortie. -->
    @if (hasCoach()) {
      <section class="card mr-current">
        <div>
          <strong>Vous êtes suivi par un coach.</strong>
          <p class="field-hint">
            Si vous mettez fin à votre collaboration, votre coach garde votre historique et vous
            redevenez libre de chercher quelqu'un d'autre. Rien n'est supprimé.
          </p>
        </div>
        <button type="button" class="btn btn-ghost btn-sm" [disabled]="busy() === 'end'"
                (click)="endCoaching()">Mettre fin au coaching</button>
      </section>
    }

    <!-- La demande écrite à l'inscription : tant que l'e-mail n'est pas confirmé, elle attend
         ici, et l'athlète doit savoir ce qui la retient. -->
    @if (pending(); as p) {
      <section class="card mr-pending" role="status">
        <app-icon name="mail" [size]="22" />
        <div>
          <strong>Confirmez votre e-mail pour que votre demande parte.</strong>
          <p class="field-hint">
            Votre message à {{ p.coachName ?? 'ce coach' }} est prêt. Il partira dès que vous
            aurez cliqué sur le lien reçu par e-mail.
          </p>
          <p class="mr__msg">« {{ p.message }} »</p>
        </div>
        <button type="button" class="btn btn-secondary btn-sm" [disabled]="resent()"
                (click)="resend()">{{ resent() ? 'E-mail renvoyé' : "Renvoyer l'e-mail" }}</button>
      </section>
    }

    @if (loading()) {
      <p class="mr-loading">Chargement…</p>
    } @else if (!requests().length && !pending()) {
      <div class="card mr-empty">
        <app-icon name="search" [size]="28" />
        <div>
          <strong>Vous n'avez encore sollicité personne.</strong>
          <p class="field-hint">
            Parcourez l'annuaire et demandez au coach qui vous convient de vous suivre.
          </p>
        </div>
        <a routerLink="/coachs" class="btn btn-primary btn-sm">Voir les coachs</a>
      </div>
    } @else {
      <ul class="mr-list">
        @for (r of requests(); track r.id) {
          <li class="card mr">
            <div class="mr__head">
              <strong class="mr__coach">{{ r.coachName }}</strong>
              <span class="badge" [class]="badge(r.status)">{{ r.statusLabel }}</span>
              <span class="mr__when">envoyée le {{ r.createdAt | date: 'dd/MM/yyyy' }}</span>
            </div>

            @if (r.offerLabel) {
              <p class="mr__offer">{{ r.offerLabel }}
                @if (r.offerAmountCents !== null) { — {{ r.offerAmountCents / 100 }} € }
              </p>
            }

            @if (r.message) { <p class="mr__msg">« {{ r.message }} »</p> }

            <!-- La question du coach est mise en avant : tant qu'elle est sans réponse, c'est
                 l'athlète qui bloque, et il doit le comprendre sans avoir à le déduire. -->
            @if (r.coachQuestion) {
              <div class="mr__q">
                <strong>{{ r.coachName }} vous demande :</strong>
                <p>{{ r.coachQuestion }}</p>
                @if (r.athleteAnswer) {
                  <p class="mr__a">Votre réponse : {{ r.athleteAnswer }}</p>
                } @else if (r.status === 'PENDING') {
                  <button type="button" class="btn btn-primary btn-sm" [disabled]="busy() === r.id"
                          (click)="answer(r)">Répondre</button>
                }
              </div>
            }

            @if (r.status === 'DECLINED' && r.declineReason) {
              <p class="mr__reason">Motif : {{ r.declineReason }}</p>
            }

            @if (r.status === 'PENDING') {
              <p class="mr__foot field-hint">
                Sans réponse d'ici le {{ r.expiresAt | date: 'dd/MM/yyyy' }}, la demande expirera.
                <button type="button" class="btn btn-ghost btn-sm" [disabled]="busy() === r.id"
                        (click)="withdraw(r)">Retirer ma demande</button>
              </p>
            } @else if (r.status === 'EXPIRED') {
              <p class="mr__foot field-hint">
                Ce coach n'a pas répondu dans le délai. Ce n'est pas un refus — vous pouvez le
                solliciter à nouveau, ou en chercher un autre.
              </p>
            }
          </li>
        }
      </ul>
    }
  `,
  styles: [`
    /* L'écran vit dans le portail athlète, qui n'ajoute ni marges ni largeur de lecture : sans
       elles, le titre collait au bord gauche et les cartes s'étiraient sur tout l'écran. */
    :host { display: block; max-width: 720px; margin-inline: auto; padding: var(--sp-5) var(--sp-4) var(--sp-12); }
    .page-head h1 { margin: 0 0 var(--sp-1); }
    .mr-past { display: flex; align-items: center; gap: var(--sp-2); padding: var(--sp-3) var(--sp-4); margin-bottom: var(--sp-4); text-decoration: none; color: var(--ink); }
    .mr-past span { flex: 1; }
    .page-head { display: flex; align-items: flex-start; justify-content: space-between; gap: var(--sp-4); flex-wrap: wrap; margin-bottom: var(--sp-5); }
    .mr-loading { color: var(--ink-3); padding: var(--sp-6) 0; }
    .mr-current { display: flex; align-items: center; justify-content: space-between; gap: var(--sp-4); padding: var(--sp-4); margin-bottom: var(--sp-4); flex-wrap: wrap; }
    .mr-current > div { flex: 1; min-width: 240px; }
    .mr-current p { margin: var(--sp-1) 0 0; }
    .mr-pending { display: flex; align-items: flex-start; gap: var(--sp-3); padding: var(--sp-4); margin-bottom: var(--sp-4); border-color: var(--primary-light); background: var(--primary-wash); flex-wrap: wrap; color: var(--primary); }
    .mr-pending > div { flex: 1; min-width: 220px; color: var(--ink); }
    .mr-pending p { margin: var(--sp-1) 0 0; }
    .mr-empty { display: flex; align-items: center; gap: var(--sp-4); padding: var(--sp-5); flex-wrap: wrap; }
    .mr-empty > div { flex: 1; min-width: 200px; }
    .mr-empty p { margin: var(--sp-1) 0 0; }
    .mr-list { list-style: none; margin: 0; padding: 0; display: flex; flex-direction: column; gap: var(--sp-3); }
    .mr { padding: var(--sp-4); }
    .mr__head { display: flex; align-items: center; gap: var(--sp-3); flex-wrap: wrap; margin-bottom: var(--sp-2); }
    .mr__coach { font-size: var(--text-lg); color: var(--ink); }
    .mr__when { color: var(--ink-3); font-size: var(--text-sm); margin-left: auto; }
    .mr__offer { margin: 0 0 var(--sp-2); font-family: var(--font-mono); font-size: var(--text-sm); color: var(--ink-2); }
    .mr__msg { margin: 0 0 var(--sp-3); color: var(--ink-2); font-size: var(--text-sm); white-space: pre-wrap; }
    .mr__q { padding: var(--sp-3); border: 1px solid var(--primary-light); background: var(--primary-wash); border-radius: var(--radius); margin-bottom: var(--sp-3); }
    .mr__q p { margin: var(--sp-1) 0 var(--sp-2); }
    .mr__a { color: var(--ink-2); font-size: var(--text-sm); }
    .mr__reason { margin: 0 0 var(--sp-2); color: var(--ink-2); font-size: var(--text-sm); }
    .mr__foot { display: flex; align-items: center; justify-content: space-between; gap: var(--sp-3); margin: 0; padding-top: var(--sp-3); border-top: 1px solid var(--hairline); flex-wrap: wrap; }
  `],
})
export class MyRequestsComponent implements OnInit {
  private readonly service = inject(CoachingRequestService);
  private readonly confirm = inject(ConfirmService);
  private readonly auth = inject(AuthService);
  private readonly toast = inject(ToastService);
  private readonly conversations = inject(ConversationService);
  readonly hasPastThreads = signal(false);

  readonly requests = signal<CoachingRequest[]>([]);
  readonly loading = signal(true);
  readonly busy = signal<string | null>(null);
  readonly pending = signal<AthleteAccount['pendingRequest']>(null);
  readonly resent = signal(false);
  /** Une demande est en route, ou n'attend que la confirmation de l'e-mail. */
  readonly waiting = computed(() =>
    !!this.pending() || this.requests().some((r) => r.status === 'PENDING'));

  /** L'athlète a un coach dès lors qu'il a une fiche : elle naît de l'acceptation. */
  readonly hasCoach = computed(() => this.auth.hasCoach());

  ngOnInit(): void {
    this.load();
    if (!this.hasCoach()) {
      this.conversations.inbox().subscribe({
        next: (list) => this.hasPastThreads.set(list.length > 0),
        error: () => this.hasPastThreads.set(false),
      });
    }
  }

  badge(status: CoachingRequest['status']): string {
    return this.service.badge(status);
  }

  /**
   * Met fin au coaching.
   *
   * <p>Le motif est facultatif : exiger une justification pour partir la demanderait à celui-là
   * même dont on veut se détacher. La confirmation dit ce qui reste — l'historique chez le coach —
   * parce que c'est la question qu'on se pose au moment de cliquer.</p>
   */
  async endCoaching(): Promise<void> {
    const note = await this.confirm.prompt({
      title: 'Mettre fin à votre coaching ?',
      message: 'Votre coach n\'aura plus accès à votre suivi et ne pourra plus vous prescrire de '
        + 'séances. Il garde votre historique ; vous pourrez chercher un autre coach.',
      confirmLabel: 'Mettre fin',
      promptLabel: 'Motif (facultatif)',
      promptOptional: true,
    });
    if (note === null) {
      return;
    }
    this.busy.set('end');
    this.service.endMyCoaching(note.trim() || null).subscribe({
      next: () => {
        this.busy.set(null);
        this.toast.success('Collaboration terminée');
        // Le rôle n'a pas changé, mais la fiche a disparu : sans rechargement du profil, la
        // navigation continuerait de proposer un calendrier qui n'existe plus.
        this.auth.loadCurrentUser().subscribe({ complete: () => this.load() });
      },
      error: (err) => {
        this.busy.set(null);
        this.toast.error(err?.error?.message ?? "La collaboration n'a pas pu être terminée");
      },
    });
  }

  async answer(r: CoachingRequest): Promise<void> {
    const note = await this.confirm.prompt({
      title: 'Répondre au coach',
      message: r.coachQuestion ?? '',
      confirmLabel: 'Envoyer',
      promptLabel: 'Votre réponse',
    });
    if (note === null || !note.trim()) {
      return;
    }
    this.busy.set(r.id);
    this.service.answer(r.id, note.trim()).subscribe({
      next: () => {
        this.busy.set(null);
        this.load();
      },
      error: (err) => {
        this.busy.set(null);
        this.toast.error(err?.error?.message ?? "La réponse n'a pas pu être envoyée");
      },
    });
  }

  async withdraw(r: CoachingRequest): Promise<void> {
    const ok = await this.confirm.ask({
      title: 'Retirer votre demande ?',
      message: `${r.coachName} ne la verra plus. Vous pourrez en envoyer une nouvelle plus tard.`,
      confirmLabel: 'Retirer',
    });
    if (!ok) {
      return;
    }
    this.busy.set(r.id);
    this.service.withdraw(r.id).subscribe({
      next: () => {
        this.busy.set(null);
        this.load();
      },
      error: (err) => {
        this.busy.set(null);
        this.toast.error(err?.error?.message ?? "La demande n'a pas pu être retirée");
      },
    });
  }

  resend(): void {
    this.auth.resendVerification().subscribe({
      next: () => {
        this.resent.set(true);
        this.toast.success('E-mail de confirmation renvoyé');
      },
    });
  }

  private load(): void {
    this.service.mine().subscribe({
      next: (list) => {
        this.requests.set(list);
        this.loading.set(false);
        // Après la liste, pas en parallèle : la lire envoie la demande préparée quand l'e-mail
        // vient d'être confirmé, et le bandeau ne doit pas annoncer une demande déjà partie.
        this.service.account().subscribe({
          next: (a) => this.pending.set(a.pendingRequest ?? null),
          error: () => this.pending.set(null),
        });
      },
      error: () => this.loading.set(false),
    });
  }
}
