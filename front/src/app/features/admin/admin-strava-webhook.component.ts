import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';
import { StravaWebhookState } from '../../core/models/admin.model';
import { AdminService } from '../../core/services/admin.service';
import { ConfirmService } from '../../core/services/confirm.service';
import { ToastService } from '../../core/services/toast.service';

/**
 * Abonnement au webhook Strava. Sans abonnement, les activités remontent quand même, au rythme
 * de la passe horaire ; avec, en quelques secondes. Un seul abonnement par application Strava,
 * d'où le geste explicite depuis l'environnement qui doit recevoir le flux.
 *
 * <p>Réglage posé une fois par environnement : sa place est dans Configuration, pas en tête du
 * tableau de bord où il occupait l'écran pour rien.</p>
 */
@Component({
  selector: 'app-admin-strava-webhook',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (strava(); as sw) {
      <div class="card asw">
        <div class="asw__body">
          <strong>Synchronisation Strava en direct</strong>
          @if (sw.subscriptions.length) {
            <p class="field-hint">
              Actif : Strava pousse les activités vers {{ sw.subscriptions[0].callbackUrl }}
            </p>
          } @else if (!sw.configured) {
            <p class="field-hint">
              Non configuré : poser <code>STRAVA_WEBHOOK_CALLBACK_URL</code> et
              <code>STRAVA_WEBHOOK_VERIFY_TOKEN</code>, puis redéployer. En attendant, les
              activités remontent par la synchronisation horaire.
            </p>
          } @else if (sw.callbackUrlProblem) {
            <!-- L'adresse est posée mais ne peut pas marcher : on le dit AVANT le bouton, sinon
                 Strava répond « callback url not verifiable » sans dire ce qu'il a appelé. -->
            <p class="field-hint asw__bad">{{ sw.callbackUrlProblem }}</p>
          } @else {
            <p class="field-hint">
              Inactif : les activités remontent à l'heure. Strava validera {{ sw.callbackUrl }}
              dès la création, l'instance doit être joignable depuis l'extérieur.
            </p>
          }
          @if (!sw.subscriptions.length) {
            <p class="field-hint">
              L'adresse doit se terminer par <code>{{ sw.expectedPath }}</code>, préfixe de
              contexte de l'API compris.
            </p>
          }
        </div>
        @if (sw.subscriptions.length) {
          <button type="button" class="btn btn-danger btn-sm" [disabled]="busy()"
                  (click)="remove(sw.subscriptions[0].id)">Retirer</button>
        } @else {
          <button type="button" class="btn btn-primary btn-sm"
                  [disabled]="busy() || !sw.configured || !!sw.callbackUrlProblem"
                  (click)="create()">
            {{ busy() ? 'Création…' : 'Activer' }}
          </button>
        }
      </div>
    }
  `,
  styles: `
    .asw { display: flex; align-items: center; justify-content: space-between; gap: var(--sp-4);
      flex-wrap: wrap; padding: var(--sp-4); }
    .asw__body { flex: 1; min-width: 240px; }
    .asw__body .field-hint { margin: 4px 0 0; line-height: 1.5; }
    .asw__bad { color: var(--danger); }
  `,
})
export class AdminStravaWebhookComponent implements OnInit {
  private readonly admin = inject(AdminService);
  private readonly confirm = inject(ConfirmService);
  private readonly toast = inject(ToastService);

  /** `null` tant qu'on n'a pas pu interroger Strava : la carte reste alors masquée. */
  readonly strava = signal<StravaWebhookState | null>(null);
  readonly busy = signal(false);

  ngOnInit(): void {
    this.load();
  }

  private load(): void {
    this.admin.stravaWebhook().subscribe({
      next: (s) => this.strava.set(s),
      error: () => this.strava.set(null),
    });
  }

  create(): void {
    this.busy.set(true);
    this.admin.createStravaWebhook().subscribe({
      next: () => {
        this.toast.success('Abonnement créé : les activités remontent maintenant en direct.');
        this.busy.set(false);
        this.load();
      },
      error: () => this.busy.set(false),
    });
  }

  async remove(id: number): Promise<void> {
    const ok = await this.confirm.ask({
      title: 'Retirer l’abonnement Strava',
      message: 'Les activités ne remonteront plus que par la synchronisation horaire. Continuer ?',
      confirmLabel: 'Retirer',
      danger: true,
    });
    if (!ok) return;
    this.busy.set(true);
    this.admin.deleteStravaWebhook(id).subscribe({
      next: () => {
        this.toast.success('Abonnement retiré.');
        this.busy.set(false);
        this.load();
      },
      error: () => this.busy.set(false),
    });
  }
}
