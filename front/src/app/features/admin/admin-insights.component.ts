import { DatePipe, DecimalPipe, PercentPipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import {
  ActivationFunnel,
  Adoption,
  CoachAtRisk,
  CoachRiskReason,
  CoachUnplanned,
  FeedbackRate,
  FunnelStep,
  PilotageDigest,
  RetentionCohorts,
} from '../../core/models/admin.model';
import { AdminService } from '../../core/services/admin.service';
import { ToastService } from '../../core/services/toast.service';
import { IconComponent } from '../../shared/components/icon/icon.component';

type CohortRole = 'ALL' | 'COACH' | 'ATHLETE';

/**
 * Indicateurs produit du hub de pilotage : qui s'active, qui revient, quelles fonctions servent,
 * et qui relancer (coachs qui décrochent, athlètes sans séance, retours qui manquent).
 *
 * <p>Chaque bloc se charge et échoue seul : une requête lente ne doit pas masquer les autres
 * chiffres, et un bloc en erreur le dit plutôt que d'afficher un zéro trompeur.</p>
 */
@Component({
  selector: 'app-admin-insights',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [DatePipe, DecimalPipe, PercentPipe, RouterLink, IconComponent],
  templateUrl: './admin-insights.component.html',
  styleUrls: ['./admin-list.scss', './admin-usage.component.scss', './admin-insights.component.scss'],
})
export class AdminInsightsComponent implements OnInit {
  private readonly admin = inject(AdminService);
  private readonly toast = inject(ToastService);

  readonly funnel = signal<ActivationFunnel | null>(null);
  readonly cohorts = signal<RetentionCohorts | null>(null);
  readonly adoption = signal<Adoption | null>(null);
  readonly atRisk = signal<CoachAtRisk[] | null>(null);
  readonly unplanned = signal<CoachUnplanned[] | null>(null);
  readonly feedback = signal<FeedbackRate | null>(null);
  readonly digest = signal<PilotageDigest | null>(null);
  readonly failed = signal<Set<string>>(new Set());

  readonly cohortRole = signal<CohortRole>('ALL');
  readonly openStep = signal<string | null>(null);
  readonly sending = signal(false);

  readonly weekColumns = [1, 2, 3, 4, 5, 6, 7, 8];

  readonly reasonLabels: Record<CoachRiskReason, string> = {
    INACTIVE: 'Plus venu depuis 14 jours',
    NO_PLAN: 'Rien de planifié la semaine prochaine',
    NO_ATHLETE: 'Aucun athlète après 7 jours',
  };

  ngOnInit(): void {
    this.loadAll();
  }

  loadAll(): void {
    this.failed.set(new Set());
    this.admin.funnel(90).subscribe({ next: (v) => this.funnel.set(v), error: () => this.fail('funnel') });
    this.loadCohorts();
    this.admin.adoption(30).subscribe({ next: (v) => this.adoption.set(v), error: () => this.fail('adoption') });
    this.admin.coachesAtRisk().subscribe({ next: (v) => this.atRisk.set(v), error: () => this.fail('risk') });
    this.admin.unplannedAthletes().subscribe({
      next: (v) => this.unplanned.set(v),
      error: () => this.fail('unplanned'),
    });
    this.admin.feedbackRate(30).subscribe({ next: (v) => this.feedback.set(v), error: () => this.fail('feedback') });
    this.admin.digestPreview().subscribe({ next: (v) => this.digest.set(v), error: () => this.fail('digest') });
  }

  setCohortRole(role: CohortRole): void {
    this.cohortRole.set(role);
    this.loadCohorts();
  }

  private loadCohorts(): void {
    this.cohorts.set(null);
    this.admin.cohorts(this.cohortRole(), 12).subscribe({
      next: (v) => this.cohorts.set(v),
      error: () => this.fail('cohorts'),
    });
  }

  private fail(block: string): void {
    this.failed.update((s) => new Set(s).add(block));
  }

  isFailed(block: string): boolean {
    return this.failed().has(block);
  }

  toggleStep(key: string): void {
    this.openStep.update((k) => (k === key ? null : key));
  }

  /** Part des inscrits ayant franchi l'étape. */
  stepShare(f: ActivationFunnel, s: FunnelStep): number {
    return f.registered ? s.count / f.registered : 0;
  }

  /** Conversion depuis l'étape précédente : là où ça décroche. */
  stepConversion(f: ActivationFunnel, i: number): number | null {
    const prev = i === 0 ? f.registered : f.steps[i - 1].count;
    return prev ? f.steps[i].count / prev : null;
  }

  /** Teinte d'une case de cohorte : plus elle est foncée, plus la cohorte revient. */
  cellStyle(v: number | null): string {
    if (v === null) return '';
    const alpha = 0.08 + Math.min(1, v) * 0.82;
    return `background: color-mix(in srgb, var(--primary) ${Math.round(alpha * 100)}%, transparent);`
      + (v > 0.5 ? ' color: var(--on-primary, #fff);' : '');
  }

  featureShare(a: Adoption, clubs: number): number {
    return a.activeClubs ? clubs / a.activeClubs : 0;
  }

  feedbackShare(done: number, withFeedback: number): number | null {
    return done ? withFeedback / done : null;
  }

  totalUnplanned(list: CoachUnplanned[]): number {
    return list.reduce((n, c) => n + c.athletes.length, 0);
  }

  mailto(email: string): string {
    return `mailto:${email}`;
  }

  sendDigest(): void {
    this.sending.set(true);
    this.admin.sendDigest().subscribe({
      next: () => {
        this.sending.set(false);
        this.toast.success('Résumé envoyé sur ton adresse.');
      },
      error: () => {
        this.sending.set(false);
        this.toast.error("Le résumé n'a pas pu être envoyé.");
      },
    });
  }
}
