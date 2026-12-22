import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  output,
  signal,
} from '@angular/core';
import { DatePipe } from '@angular/common';
import { Router } from '@angular/router';
import {
  ExerciseGuidance,
  ScheduledStrength,
  StrengthPrescriptionView,
} from '../../core/models/strength.model';
import { AthletePortalService } from '../../core/services/athlete-portal.service';
import { toIsoDate } from '../../core/utils/iso-date';
import { IconComponent } from '../../shared/components/icon/icon.component';
import { StrengthPrescriptionViewComponent } from '../../shared/components/strength-prescription-view/strength-prescription-view.component';
import { BottomSheetComponent } from '../../shared/components/ui';

/**
 * Lire une séance de renforcement depuis l'agenda, sans la commencer.
 *
 * <p>Toucher une séance de renfo proposait de la <i>déplacer</i>, et rien d'autre : son contenu
 * n'existait que dans le mode séance, le jour même. L'athlète découvrait donc en salle le matériel
 * et les charges qu'il aurait voulu préparer la veille.</p>
 *
 * <p>La feuille est en lecture seule. La saisie reste au mode séance, qu'on ne propose que le jour
 * dit : ouvrir demain une séance de samedi ne doit pas pouvoir l'enregistrer comme faite.</p>
 */
@Component({
  selector: 'app-strength-detail-sheet',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    BottomSheetComponent,
    DatePipe,
    IconComponent,
    StrengthPrescriptionViewComponent,
  ],
  template: `
    <app-bottom-sheet [(open)]="open" title="Séance de renforcement">
      @if (session(); as s) {
        <div class="sds">
          <div>
            <strong class="sds__title">{{ s.title }}</strong>
            <p class="sds__date field-hint">
              {{ s.scheduledDate | date: 'EEEE d MMMM' }}
              @if (s.completed) {
                <span class="badge badge-success">Réalisé</span>
              }
            </p>
          </div>

          @switch (state()) {
            @case ('loading') {
              <div class="skeleton sds__skeleton"></div>
            }
            @case ('error') {
              <div class="alert alert-danger" role="alert">
                Le contenu de la séance n'a pas pu être chargé.
                <button type="button" class="btn btn-ghost btn-sm" (click)="load(s)">
                  Réessayer
                </button>
              </div>
            }
            @case ('ready') {
              <app-strength-prescription-view
                [prescription]="prescription()"
                [guidance]="guidance()"
              />
            }
          }

          @if (canStart()) {
            <button type="button" class="btn btn-primary btn-lg" (click)="start(s)">
              <app-icon name="play" [size]="18" /> Démarrer la séance
            </button>
          }
          <button type="button" class="btn btn-ghost" (click)="askMove(s)">
            <app-icon name="move" [size]="15" /> Déplacer la séance
          </button>
        </div>
      }
    </app-bottom-sheet>
  `,
  styles: [
    `
      .sds {
        display: flex;
        flex-direction: column;
        gap: var(--sp-3);
      }
      .sds__title {
        color: var(--ink);
      }
      .sds__date {
        margin: 2px 0 0;
      }
      .sds__date::first-letter {
        text-transform: uppercase;
      }
      .sds__skeleton {
        height: 160px;
        border-radius: var(--radius);
      }
    `,
  ],
})
export class StrengthDetailSheetComponent {
  private readonly portal = inject(AthletePortalService);
  private readonly router = inject(Router);

  /** L'athlète veut déplacer la séance : l'agenda tient déjà la feuille de choix du jour. */
  readonly move = output<ScheduledStrength>();

  readonly open = signal(false);
  readonly session = signal<ScheduledStrength | null>(null);
  readonly state = signal<'loading' | 'ready' | 'error'>('loading');
  readonly prescription = signal<StrengthPrescriptionView | null>(null);
  readonly guidance = signal<Record<string, ExerciseGuidance>>({});

  readonly canStart = computed(() => {
    const s = this.session();
    return !!s && !s.completed && s.scheduledDate === toIsoDate(new Date());
  });

  show(session: ScheduledStrength): void {
    this.session.set(session);
    this.open.set(true);
    this.load(session);
  }

  load(session: ScheduledStrength): void {
    this.state.set('loading');
    this.prescription.set(null);
    this.guidance.set({});
    // Une réponse lente ne doit pas remplir la feuille d'une autre séance ouverte entre-temps.
    const stillShown = () => this.session()?.id === session.id;
    this.portal.ppPrescription(session.id).subscribe({
      next: (rx) => {
        if (!stillShown()) return;
        this.prescription.set(rx);
        this.state.set('ready');
      },
      error: () => {
        if (stillShown()) this.state.set('error');
      },
    });
    // Sans les consignes, la séance reste lisible : leur échec ne se signale pas.
    this.portal.ppExerciseGuidance(session.id).subscribe({
      next: (list) => {
        if (stillShown())
          this.guidance.set(Object.fromEntries(list.map((g) => [g.id, g])));
      },
      error: () => undefined,
    });
  }

  start(session: ScheduledStrength): void {
    this.open.set(false);
    void this.router.navigate(['/athlete/session', session.id]);
  }

  askMove(session: ScheduledStrength): void {
    this.open.set(false);
    this.move.emit(session);
  }
}
