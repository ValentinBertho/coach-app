import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
} from '@angular/core';
import { AuthService } from '../../../core/services/auth.service';
import {
  CalculatedBlock,
  CalculatedBlockEntry,
  CalculatedStepEntry,
  courseBlockTypeLabel,
  CourseDrill,
  WorkoutPrescription,
} from '../../../core/models/course.model';
import { RangePrescriptionPillComponent } from '../range-prescription-pill/range-prescription-pill.component';
import {
  formatBlockDistance,
  formatBlockDuration,
  formatBlockSets,
  formatBlockVolume,
  SplitBounds,
  splitBounds,
} from '../../../core/utils/prescription-format';

interface Section {
  key: 'warmup' | 'main' | 'cooldown';
  label: string;
}

/**
 * Affichage en lecture seule de la prescription course en **fourchettes** (CDC §1 :
 * jamais de valeur sèche). Rend le snapshot figé + les cibles calculées pour l'athlète
 * (allure min–max, FC, RPE) par bloc, échauffement / corps / retour au calme.
 *
 * Partagé entre la séance du jour (athlète) et la fiche séance (coach) pour garantir
 * un rendu identique des cibles. Si aucune cible n'est calculable (pas de snapshot
 * structuré), le parent retombe sur l'ancien rendu par zones.
 */
@Component({
  selector: 'app-course-prescription-view',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RangePrescriptionPillComponent],
  template: `
    @if (prescription()?.unreadable) {
      <p class="alert alert-danger cpv__unreadable" role="alert">
        Le contenu prévu de cette séance n'a pas pu être relu. Ce n'est pas une séance
        vide : l'incident a été enregistré.
      </p>
    } @else if (hasContent()) {
      <div class="cpv">
        @for (sec of sections; track sec.key) {
          @if (entries(sec.key).length) {
            <section class="cpv__sec">
              <h4 class="cpv__sec-title">{{ sec.label }}</h4>
              @for (e of entries(sec.key); track e.block.id) {
                <div class="cpv__block">
                  <div class="cpv__head">
                    <span class="cpv__type">{{ blockTitle(e) }}</span>
                    @if (volume(e); as v) {
                      <span class="cpv__vol">{{ v }}</span>
                    }
                  </div>
                  <!-- Enchaînement : chaque allure avec sa cible, dans l'ordre où elle se court.
                       Un bloc n'en portait qu'une, et « 8 × (200 / 400) » ne pouvait donc pas
                       s'afficher — pas plus qu'il ne pouvait s'écrire. -->
                  @if (stepsOf(e).length) {
                    <div class="cpv__chain">
                      @for (se of stepsOf(e); track se.step.id) {
                        <div class="cpv__step">
                          <div class="cpv__head">
                            <span class="cpv__step-idx">{{ $index + 1 }}</span>
                            @if (stepVolume(se); as v) {
                              <span class="cpv__vol">{{ v }}</span>
                            }
                          </div>
                          <div class="cpv__pills">
                            @if (
                              se.calc?.computable &&
                              se.calc?.paceMinLabel &&
                              showPace(se)
                            ) {
                              <app-range-prescription-pill
                                label="Allure"
                                [min]="se.calc!.paceMinSecPerKm"
                                [max]="se.calc!.paceMaxSecPerKm"
                                [format]="paceFmt"
                                unit="/km"
                              />
                              @if (se.calc?.paceEstimated) {
                                <span
                                  class="cpv__est"
                                  title="Allure estimée à partir du VDOT (pas de test lactate)"
                                  >estimée</span
                                >
                              }
                            }
                            @if (splitOf(se.calc, se.step); as sp) {
                              <app-range-prescription-pill
                                [label]="sp.kind === 'time' ? 'Temps' : 'Distance'"
                                [min]="sp.lo"
                                [max]="sp.hi"
                                [format]="sp.kind === 'time' ? timeFmt : distFmt"
                              />
                            }
                            @if (
                              se.calc?.computable &&
                              se.calc?.speedMinKmh != null &&
                              showSpeed(se)
                            ) {
                              <app-range-prescription-pill
                                label="Vitesse"
                                [min]="se.calc!.speedMinKmh"
                                [max]="se.calc!.speedMaxKmh"
                                [format]="speedFmt"
                                unit="km/h"
                              />
                            }
                            @if (se.calc?.hrMin != null) {
                              <app-range-prescription-pill
                                label="FC"
                                [min]="se.calc!.hrMin"
                                [max]="se.calc!.hrMax"
                                unit="bpm"
                              />
                            }
                            @if (se.calc?.rpeMin != null) {
                              <app-range-prescription-pill
                                label="RPE"
                                [min]="se.calc!.rpeMin"
                                [max]="se.calc!.rpeMax"
                              />
                            }
                          </div>
                          @if (se.step.recovery) {
                            <div class="cpv__rec">
                              Récup{{
                                stepRecoveryVol(se)
                                  ? ' : ' + stepRecoveryVol(se)
                                  : ''
                              }}
                              @if (
                                se.recoveryCalc?.computable &&
                                se.recoveryCalc?.paceMinLabel
                              ) {
                                <span class="cpv__rec-pace"
                                  >{{ se.recoveryCalc!.paceMinLabel }}–{{
                                    se.recoveryCalc!.paceMaxLabel
                                  }}
                                  /km</span
                                >
                              }
                            </div>
                          }
                          @if (se.step.note) {
                            <p class="cpv__note">{{ se.step.note }}</p>
                          }
                        </div>
                      }
                    </div>
                  }
                  <div class="cpv__pills">
                    @if (
                      e.calc?.computable && e.calc?.paceMinLabel && showPace(e)
                    ) {
                      <app-range-prescription-pill
                        label="Allure"
                        [min]="e.calc!.paceMinSecPerKm"
                        [max]="e.calc!.paceMaxSecPerKm"
                        [format]="paceFmt"
                        unit="/km"
                      />
                      @if (e.calc?.paceEstimated) {
                        <span
                          class="cpv__est"
                          title="Allure estimée à partir du VDOT (pas de test lactate)"
                          >estimée</span
                        >
                      }
                    }
                    @if (splitOf(e.calc, e.block); as sp) {
                      <app-range-prescription-pill
                        [label]="sp.kind === 'time' ? 'Temps' : 'Distance'"
                        [min]="sp.lo"
                        [max]="sp.hi"
                        [format]="sp.kind === 'time' ? timeFmt : distFmt"
                      />
                    }
                    @if (
                      e.calc?.computable &&
                      e.calc?.speedMinKmh != null &&
                      showSpeed(e)
                    ) {
                      <app-range-prescription-pill
                        label="Vitesse"
                        [min]="e.calc!.speedMinKmh"
                        [max]="e.calc!.speedMaxKmh"
                        [format]="speedFmt"
                        unit="km/h"
                      />
                    }
                    @if (e.calc?.hrMin != null) {
                      <app-range-prescription-pill
                        label="FC"
                        [min]="e.calc!.hrMin"
                        [max]="e.calc!.hrMax"
                        unit="bpm"
                      />
                    }
                    @if (e.calc?.rpeMin != null) {
                      <app-range-prescription-pill
                        label="RPE"
                        [min]="e.calc!.rpeMin"
                        [max]="e.calc!.rpeMax"
                      />
                    }
                  </div>
                  <!-- La récupération s'affiche dès qu'elle existe. Elle était conditionnée à son *allure* :
                       une récup sans cible d'allure — le cas le plus courant, on trotte — disparaissait
                       entièrement, y compris sa durée. L'athlète lisait « 5 × 2000 m » sans savoir
                       combien de temps il récupérait entre les répétitions. -->
                  @if (e.block.recovery && !stepsOf(e).length) {
                    <div class="cpv__rec">
                      Récup{{ recoveryVol(e) ? ' : ' + recoveryVol(e) : '' }}
                      @if (
                        e.recoveryCalc?.computable &&
                        e.recoveryCalc?.paceMinLabel
                      ) {
                        <span class="cpv__rec-pace"
                          >{{ e.recoveryCalc!.paceMinLabel }}–{{
                            e.recoveryCalc!.paceMaxLabel
                          }}
                          /km</span
                        >
                      }
                    </div>
                  }
                  <!-- Récup entre séries : sans elle, un bloc doublé s'annonce comme s'il
                       s'enchaînait sans pause. -->
                  @if (hasSetRecovery(e)) {
                    <div class="cpv__rec">
                      Récup entre séries{{
                        setRecoveryVol(e) ? ' : ' + setRecoveryVol(e) : ''
                      }}
                    </div>
                  }
                  @if (drillsOf(e); as ds) {
                    @if (ds.length) {
                      <div class="cpv__drills">
                        <span class="cpv__drills-lb">Éducatifs</span>
                        @for (d of ds; track d.id) {
                          @if (d.videoUrl) {
                            <a
                              class="cpv__drill"
                              [href]="d.videoUrl"
                              target="_blank"
                              rel="noopener"
                              >▶ {{ d.name }}</a
                            >
                          } @else {
                            <span class="cpv__drill">{{ d.name }}</span>
                          }
                        }
                      </div>
                    }
                  }
                  @if (e.block.note) {
                    <p class="cpv__note">{{ e.block.note }}</p>
                  }
                </div>
              }
            </section>
          }
        }
        @if (hasEstimated()) {
          <p class="cpv__legend">
            ⚠︎ Allures <strong>estimées</strong> à partir du VDOT (aucun test
            lactate). Un test lactate affinera tes seuils.
          </p>
        }
      </div>
    }
  `,
  styles: [
    `
      .cpv {
        display: flex;
        flex-direction: column;
        gap: var(--sp-3);
      }
      .cpv__sec {
        display: flex;
        flex-direction: column;
        gap: var(--sp-2);
      }
      .cpv__sec-title {
        margin: 0;
        font-size: var(--text-xs);
        text-transform: uppercase;
        letter-spacing: 0.05em;
        color: var(--ink-3);
      }
      .cpv__block {
        display: flex;
        flex-direction: column;
        gap: 6px;
        padding: var(--sp-2) var(--sp-3);
        border: 1px solid var(--hairline);
        border-radius: var(--radius-md);
        background: var(--surface, transparent);
      }
      .cpv__head {
        display: flex;
        align-items: baseline;
        justify-content: space-between;
        gap: var(--sp-2);
      }
      .cpv__type {
        font-weight: 700;
        color: var(--ink);
      }
      .cpv__vol {
        font-variant-numeric: tabular-nums;
        color: var(--ink-2);
        font-size: var(--text-sm);
      }
      .cpv__pills {
        display: flex;
        flex-wrap: wrap;
        gap: 6px;
      }
      .cpv__rec {
        font-size: var(--text-sm);
        color: var(--ink-3);
      }
      .cpv__chain {
        display: flex;
        flex-direction: column;
        gap: 6px;
        padding-left: var(--sp-2);
        border-left: 2px solid
          color-mix(in srgb, var(--dari-teal, currentColor) 35%, transparent);
      }
      .cpv__step {
        display: flex;
        flex-direction: column;
        gap: 4px;
      }
      .cpv__step-idx {
        min-width: 20px;
        height: 20px;
        display: inline-flex;
        align-items: center;
        justify-content: center;
        border-radius: var(--radius-full);
        background: var(--paper-sunk);
        border: 1px solid var(--hairline);
        font-size: var(--text-xs);
        font-weight: 700;
        color: var(--ink-3);
      }
      .cpv__rec-pace {
        font-variant-numeric: tabular-nums;
        color: var(--ink-2);
      }
      .cpv__note {
        margin: 0;
        font-size: var(--text-sm);
        color: var(--ink-3);
        font-style: italic;
      }
      .cpv__drills {
        display: flex;
        flex-wrap: wrap;
        align-items: center;
        gap: 6px;
      }
      .cpv__drills-lb {
        font-size: var(--text-xs);
        text-transform: uppercase;
        letter-spacing: 0.05em;
        color: var(--ink-3);
      }
      .cpv__drill {
        font-size: var(--text-sm);
        color: var(--primary);
        text-decoration: none;
        padding: 2px 8px;
        border: 1px solid var(--hairline);
        border-radius: var(--radius-full);
      }
      a.cpv__drill:hover {
        background: var(--paper-sunk);
      }
      .cpv__est {
        align-self: center;
        font-size: var(--text-xs);
        font-weight: 700;
        text-transform: uppercase;
        letter-spacing: 0.04em;
        color: var(--warning-text, var(--ink-2));
        background: var(--warning-bg);
        padding: 2px 8px;
        border-radius: var(--radius-full);
      }
      .cpv__unreadable {
        margin: 0;
      }
      .cpv__legend {
        margin: 0;
        font-size: var(--text-xs);
        color: var(--ink-3);
      }
    `,
  ],
})
export class CoursePrescriptionViewComponent {
  private readonly auth = inject(AuthService);

  readonly prescription = input.required<WorkoutPrescription | null>();

  readonly sections: Section[] = [
    { key: 'warmup', label: 'Échauffement' },
    { key: 'main', label: 'Corps de séance' },
    { key: 'cooldown', label: 'Retour au calme' },
  ];

  /**
   * Unité d'allure préférée du coach / de l'athlète (Paramètres). On n'affiche qu'un registre à
   * la fois : deux pastilles pour la même cible (min/km ET km/h) noient l'information.
   * Repli automatique si l'unité préférée n'est pas calculable pour ce bloc.
   */
  private readonly prefersSpeed = computed(
    () => this.auth.paceUnit() === 'SPEED',
  );

  /** Affiche l'allure si elle est préférée, ou si la vitesse n'est pas calculable pour ce bloc. */
  showPace(e: { calc: CalculatedBlock | null }): boolean {
    return !this.prefersSpeed() || e.calc?.speedMinKmh == null;
  }

  /** Symétrique : la vitesse si elle est préférée, ou si l'allure manque. */
  showSpeed(e: { calc: CalculatedBlock | null }): boolean {
    return this.prefersSpeed() || !e.calc?.paceMinLabel;
  }

  /** Les allures d'un enchaînement ; liste vide pour un bloc simple. */
  stepsOf(e: CalculatedBlockEntry): CalculatedStepEntry[] {
    return e.steps ?? [];
  }

  stepVolume(se: CalculatedStepEntry): string | null {
    return this.distOrTime(se.step.distanceM, se.step.durationS, se.step.open);
  }

  stepRecoveryVol(se: CalculatedStepEntry): string {
    const r = se.step.recovery;
    return r
      ? (this.distOrTime(r.distanceM ?? null, r.durationS ?? null, r.open) ?? '')
      : '';
  }

  /**
   * Temps d'une répétition en distance (« 400 m » → 1'22–1'23), ou distance d'une répétition en
   * durée, à l'allure prescrite. Le volume de l'unité est celui d'une répétition.
   */
  splitOf(
    calc: CalculatedBlock | null,
    unit: { distanceM?: number | null; durationS?: number | null },
  ): SplitBounds | null {
    if (!calc?.computable) return null;
    return splitBounds(calc.paceMinSecPerKm, calc.paceMaxSecPerKm, unit.distanceM, unit.durationS);
  }

  readonly timeFmt = (s: number): string => formatBlockDuration(s);
  readonly distFmt = (m: number): string => formatBlockDistance(m);

  readonly paceFmt = (secPerKm: number): string => {
    const m = Math.floor(secPerKm / 60);
    const s = Math.round(secPerKm % 60);
    return `${m}:${s.toString().padStart(2, '0')}`;
  };

  /** Vitesse à une décimale (ex. « 14,4 »), virgule décimale FR. */
  readonly speedFmt = (kmh: number): string =>
    (Math.round(kmh * 10) / 10).toString().replace('.', ',');

  /** Au moins un bloc dans le snapshot calculé : sinon le parent garde le rendu zones. */
  readonly hasContent = computed(() => {
    const c = this.prescription()?.calculated;
    return !!c && c.warmup.length + c.main.length + c.cooldown.length > 0;
  });

  /** Au moins une allure estimée (VDOT, sans seuil mesuré) → affiche la légende. */
  readonly hasEstimated = computed(() => {
    const c = this.prescription()?.calculated;
    if (!c) return false;
    return [...c.warmup, ...c.main, ...c.cooldown].some(
      (e) =>
        e.calc?.paceEstimated ||
        (e.steps ?? []).some((se) => se.calc?.paceEstimated),
    );
  });

  /** Index id → éducatif, pour résoudre les drills attachés à un bloc. */
  readonly drillsById = computed(() => {
    const map = new Map<string, CourseDrill>();
    for (const d of this.prescription()?.drills ?? []) {
      map.set(d.id, d);
    }
    return map;
  });

  entries(key: Section['key']): CalculatedBlockEntry[] {
    return this.prescription()?.calculated?.[key] ?? [];
  }

  drillsOf(e: CalculatedBlockEntry): CourseDrill[] {
    const ids = e.block.drillIds ?? [];
    const map = this.drillsById();
    return ids.map((id) => map.get(id)).filter((d): d is CourseDrill => !!d);
  }

  blockTitle(e: CalculatedBlockEntry): string {
    return courseBlockTypeLabel(e.block.type);
  }

  /**
   * Volume d'un bloc, séries comprises : « 2 × (6 × 400 m) ». Les parenthèses ne sont pas
   * décoratives — sans elles, « 2 × 6 × 400 m » se lit aussi bien comme douze répétitions
   * d'affilée, ce qui n'est pas la séance prescrite.
   */
  volume(e: CalculatedBlockEntry): string | null {
    return formatBlockSets(e.block) || null;
  }

  recoveryVol(e: CalculatedBlockEntry): string {
    const r = e.block.recovery!;
    return this.distOrTime(r.distanceM ?? null, r.durationS ?? null, r.open) ?? '';
  }

  /** Récupération entre séries, quand le bloc en porte plusieurs. */
  setRecoveryVol(e: CalculatedBlockEntry): string {
    const r = e.block.setRecovery;
    if (!r) return '';
    return this.distOrTime(r.distanceM ?? null, r.durationS ?? null) ?? '';
  }

  /** Le bloc est-il répété en séries, avec une récupération entre elles à annoncer ? */
  hasSetRecovery(e: CalculatedBlockEntry): boolean {
    return (e.block.sets ?? 1) > 1 && !!e.block.setRecovery;
  }

  /** Écriture partagée par tous les écrans qui montrent une prescription (cf. prescription-format). */
  private distOrTime(
    distanceM: number | null | undefined,
    durationS: number | null | undefined,
    open?: boolean | null,
  ): string | null {
    return formatBlockVolume(distanceM, durationS, open) || null;
  }
}
