import { ChangeDetectionStrategy, Component, OnInit, computed, inject, input, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { CoachProfileService, SignatureSettings } from '../../core/services/coach-profile.service';
import { ToastService } from '../../core/services/toast.service';
import { SessionProfileComponent } from '../../shared/components/session-profile/session-profile.component';
import { profileDurationLabel } from '../../shared/components/session-profile/session-profile.model';

/**
 * La séance en couverture de la page publique.
 *
 * <p>Le coach n'a rien à faire pour qu'elle existe : la page prend la séance qu'il donne le plus.
 * Ici il voit laquelle, en choisit une autre, y met un mot, ou la retire.</p>
 */
@Component({
  selector: 'app-coach-signature',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterLink, SessionProfileComponent],
  template: `
    @if (settings(); as s) {
      <section class="card cs" aria-labelledby="cs-title">
        <h2 id="cs-title">La séance en couverture</h2>
        <p class="field-hint">
          Ta page s'ouvre sur le dessin d'une de tes séances. Seule sa forme est montrée, jamais les
          allures ni les athlètes.
        </p>

        @if (preview(); as p) {
          <div class="cs__night">
            <p><strong>{{ p.name }}</strong><span>{{ duration(p.durationS) }}</span></p>
            <app-session-profile [segments]="p.segments" [compact]="true" />
          </div>
        } @else {
          <p class="cs__none">
            {{ hidden() ? 'Ta page s\\'affiche sans dessin.'
              : 'Rien à dessiner pour l\\'instant : la séance apparaîtra dès que tu en auras planifié une depuis ta bibliothèque.' }}
          </p>
        }

        @if (!hidden()) {
          @if (s.choices.length) {
            <div class="form-group">
              <label for="cs-template">Séance montrée</label>
              <select id="cs-template" class="form-control"
                      (change)="edit(); templateId.set($any($event.target).value || null)">
                <option value="" [selected]="!templateId()">Celle que je donne le plus souvent</option>
                @for (c of s.choices; track c.id) {
                  <option [value]="c.id" [selected]="templateId() === c.id">{{ c.name }}</option>
                }
              </select>
              <span class="field-hint">Une séance que tu choisis s'affiche sous son nom de bibliothèque.</span>
            </div>
          }
          @if (templateId()) {
          <div class="form-group">
            <label for="cs-note">Ton mot sur cette séance (facultatif)</label>
            <textarea id="cs-note" class="form-control" rows="3" maxlength="400" [value]="note()"
                      placeholder="Pourquoi tu la donnes, ce qu'elle apprend"
                      (input)="edit(); note.set($any($event.target).value)"></textarea>
          </div>
          }
        }
        <label class="consent-check">
          <input type="checkbox" [checked]="hidden()" (change)="edit(); hidden.set($any($event.target).checked)" />
          <span>Ne pas montrer de séance</span>
        </label>

        <div class="cs__acts">
          @if (slug()) {
            <a class="btn btn-ghost" [routerLink]="['/coachs', slug()]" [queryParams]="{ via: 'lien' }"
               target="_blank" rel="noopener">Voir ma page</a>
          }
          <button type="button" class="btn" [class.btn-primary]="dirty()" [class.btn-secondary]="!dirty()"
                  [disabled]="saving() || !dirty()" (click)="save()">
            {{ saving() ? 'Enregistrement…' : 'Enregistrer' }}
          </button>
        </div>
      </section>
    }
  `,
  styles: [`
    .cs { padding: var(--sp-5); margin-bottom: var(--sp-4); }
    .cs h2 { margin: 0 0 var(--sp-1); font-size: var(--text-lg); }
    .cs__night { margin: var(--sp-4) 0; padding-top: var(--sp-4); border-radius: var(--radius); overflow: hidden; background: var(--night); color: var(--night-text); --profile-h: 88px; }
    .cs__night p { display: flex; align-items: baseline; justify-content: space-between; gap: var(--sp-3); margin: 0 0 var(--sp-4); padding: 0 var(--sp-4); }
    .cs__night span { flex: none; color: var(--night-text-2); font-size: var(--text-sm); }
    .cs__none { margin: var(--sp-4) 0; color: var(--ink-2); }
    .cs__acts { display: flex; justify-content: flex-end; gap: var(--sp-2); margin-top: var(--sp-4); flex-wrap: wrap; }
  `],
})
export class CoachSignatureComponent implements OnInit {
  private readonly service = inject(CoachProfileService);
  private readonly toast = inject(ToastService);

  /** L'adresse de la page, quand elle est en ligne. */
  readonly slug = input<string | null>(null);

  readonly settings = signal<SignatureSettings | null>(null);
  readonly templateId = signal<string | null>(null);
  readonly note = signal('');
  readonly hidden = signal(false);
  readonly dirty = signal(false);
  readonly saving = signal(false);

  /** Ce que la page montrera : la séance choisie, sinon celle que le serveur a retenue. */
  readonly preview = computed(() => {
    const s = this.settings();
    if (!s || this.hidden()) return null;
    const id = this.templateId();
    if (id) return s.choices.find((c) => c.id === id) ?? null;
    return s.automatic;
  });

  ngOnInit(): void {
    // Sans réponse, le bloc ne s'affiche pas : le reste de l'éditeur n'en dépend pas.
    this.service.signature().subscribe({ next: (s) => this.apply(s), error: () => undefined });
  }

  edit(): void {
    this.dirty.set(true);
  }

  duration(seconds: number): string {
    return profileDurationLabel(seconds);
  }

  save(): void {
    this.saving.set(true);
    this.service.saveSignature({
      templateId: this.templateId(), note: this.note().trim() || null, hidden: this.hidden(),
    }).subscribe({
      next: (s) => {
        this.saving.set(false);
        this.apply(s);
        this.toast.success('Couverture enregistrée');
      },
      error: (err) => {
        this.saving.set(false);
        this.toast.error(err?.error?.message ?? "La couverture n'a pas pu être enregistrée");
      },
    });
  }

  private apply(s: SignatureSettings): void {
    this.settings.set(s);
    this.templateId.set(s.templateId);
    this.note.set(s.note ?? '');
    this.hidden.set(s.hidden);
    this.dirty.set(false);
  }
}
