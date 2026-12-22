import {
  ChangeDetectionStrategy,
  Component,
  OnInit,
  inject,
  input,
  signal,
} from '@angular/core';
import { IconComponent } from '../../shared/components/icon/icon.component';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { Router, RouterLink } from '@angular/router';
import { Observable, of } from 'rxjs';
import { catchError, map, switchMap } from 'rxjs/operators';
import { Athlete, AthleteRequest } from '../../core/models/athlete.model';
import { TrainingGroup } from '../../core/models/training-group.model';
import { AthleteService } from '../../core/services/athlete.service';
import { AuthService } from '../../core/services/auth.service';
import { PhysioService } from '../../core/services/physio.service';
import { ToastService } from '../../core/services/toast.service';
import { TrainingGroupService } from '../../core/services/training-group.service';
import { parseDuration } from '../../core/utils/duration';
import { SkeletonComponent } from '../../shared/components/skeleton/skeleton.component';

type ReferenceKind = 'D5KM' | 'D10KM' | 'SEMI' | 'MARATHON' | 'VMA';

/** Bornes d'un chrono plausible (s/km) : du record du monde à la marche. */
const FASTEST_S_PER_KM = 140;
const SLOWEST_S_PER_KM = 720;

const REFERENCE_KINDS: { value: ReferenceKind; label: string; km?: number; example?: string }[] = [
  { value: 'D5KM', label: '5 km', km: 5, example: '22:30' },
  { value: 'D10KM', label: '10 km', km: 10, example: '45:30' },
  { value: 'SEMI', label: 'Semi-marathon', km: 21.097, example: '1:42:00' },
  { value: 'MARATHON', label: 'Marathon', km: 42.195, example: '3:45:00' },
  { value: 'VMA', label: 'VMA' },
];

/** « 45:30 », « 45'30 », « 1:42:00 » ou « 1h42 » : les écritures courantes d'un chrono. */
function parseChrono(raw: string): number | null {
  const text = raw.replace(/\s+/g, '').replace(/[’'′]/g, ':').replace(/[”"″]|::/g, '');
  const hours = /^(\d+)h(\d{1,2})?(?::?(\d{1,2}))?$/i.exec(text);
  return hours
    ? parseDuration(`${hours[1]}:${hours[2] ?? '0'}:${hours[3] ?? '0'}`)
    : parseDuration(text.replace(/:$/, ''));
}

@Component({
  selector: 'app-athlete-form',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [SkeletonComponent, IconComponent, ReactiveFormsModule, RouterLink],
  templateUrl: './athlete-form.component.html',
  styleUrl: './athletes.scss',
})
export class AthleteFormComponent implements OnInit {
  /**
   * Athlète à modifier, lié au paramètre de route `:athleteId` ; absent en création.
   *
   * <p>Cette entrée s'appelait `id`. La route, elle, déclare `:athleteId` : la liaison d'entrées
   * de route n'avait rien à poser, et le formulaire — qui déduit son mode de la présence de cet
   * identifiant — s'ouvrait sur « Nouvel athlète » depuis le bouton « Modifier » d'une fiche.
   * Enregistrer y aurait créé un doublon.</p>
   */
  readonly athleteId = input<string>();

  private readonly fb = inject(FormBuilder);
  private readonly athleteService = inject(AthleteService);
  private readonly physioService = inject(PhysioService);
  private readonly groupService = inject(TrainingGroupService);
  private readonly router = inject(Router);
  private readonly toast = inject(ToastService);

  /**
   * Le serveur n'envoie d'invitation que si l'adresse du coach est confirmée. Sans le dire ici, le
   * premier geste d'un nouveau coach finissait sur un refus.
   */
  readonly canInvite = inject(AuthService).currentUser()?.emailVerified !== false;

  readonly submitting = signal(false);
  readonly loading = signal(false);
  readonly groups = signal<TrainingGroup[]>([]);

  /** « Compléter plus tard » : replié à la création, pour qu'elle tienne en quatre champs. */
  readonly moreOpen = signal(false);
  readonly referenceKinds = REFERENCE_KINDS;
  /** Le chrono saisi a été refusé à l'envoi : l'erreur reste affichée tant qu'il est illisible. */
  private readonly referenceChecked = signal(false);

  get isEdit(): boolean {
    return !!this.athleteId();
  }

  readonly form = this.fb.group({
    firstName: ['', [Validators.required, Validators.maxLength(120)]],
    lastName: ['', [Validators.required, Validators.maxLength(120)]],
    email: ['', [Validators.email]],
    birthDate: [''],
    sex: [''],
    level: [''],
    hrMax: [null as number | null, [Validators.min(100), Validators.max(230)]],
    hrRest: [null as number | null, [Validators.min(25), Validators.max(120)]],
    vma: [null as number | null, [Validators.min(5)]],
    weightKg: [null as number | null, [Validators.min(20)]],
    medicalNotes: ['', [Validators.maxLength(2048)]],
    groupId: [''],
    privateAthlete: [false],
    // À la création seulement : un chrono, ou la VMA, saisi dans le même champ.
    referenceKind: ['D10KM' as ReferenceKind],
    reference: [''],
  });

  ngOnInit(): void {
    this.groupService.list().subscribe((g) => this.groups.set(g));
    const id = this.athleteId();
    if (id) {
      this.loading.set(true);
      this.athleteService.get(id).subscribe({
        next: (a) => {
          this.form.patchValue(a);
          this.loading.set(false);
        },
        error: () => {
          this.loading.set(false);
          this.router.navigate(['/app/athletes']);
        },
      });
    }
  }

  isVma(): boolean {
    return this.form.controls.referenceKind.value === 'VMA';
  }

  referencePlaceholder(): string {
    return REFERENCE_KINDS.find((k) => k.value === this.form.controls.referenceKind.value)?.example ?? '';
  }

  /** Le bouton dit ce qui va se passer : un e-mail part, ou non. */
  submitLabel(): string {
    if (this.isEdit) return 'Enregistrer';
    return this.canInvite && this.form.controls.email.value?.trim() ? 'Créer et inviter' : 'Créer l’athlète';
  }

  referenceError(): string | null {
    if (!this.referenceChecked() || !this.hasReference() || this.referenceValue() !== null) return null;
    return this.isVma()
      ? 'VMA attendue entre 8 et 25 km/h, par exemple 15,5.'
      : `Chrono illisible ou improbable. Écris-le comme ${this.referencePlaceholder()}.`;
  }

  private hasReference(): boolean {
    return !this.isEdit && !!this.form.controls.reference.value?.trim();
  }

  /** Secondes pour un chrono, km/h pour une VMA ; `null` si vide, illisible ou improbable. */
  private referenceValue(): number | null {
    const raw = this.form.controls.reference.value?.trim() ?? '';
    if (!raw) return null;
    if (this.isVma()) {
      const v = Number(raw.replace(',', '.'));
      return v >= 8 && v <= 25 ? v : null;
    }
    const km = REFERENCE_KINDS.find((k) => k.value === this.form.controls.referenceKind.value)!.km!;
    const seconds = parseChrono(raw);
    const pace = seconds ? seconds / km : 0;
    return pace >= FASTEST_S_PER_KM && pace <= SLOWEST_S_PER_KM ? seconds : null;
  }

  submit(): void {
    this.referenceChecked.set(true);
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      // L'erreur peut être dans la partie repliée : on l'ouvre, sinon le bouton semble mort.
      const main = ['firstName', 'lastName', 'email'] as const;
      if (main.every((name) => this.form.controls[name].valid)) this.moreOpen.set(true);
      return;
    }
    if (this.hasReference() && this.referenceValue() === null) return;
    this.submitting.set(true);
    const payload = this.toRequest();
    const id = this.athleteId();
    const call = id
      ? this.athleteService.update(id, payload)
      : this.create(payload);

    call.subscribe({
      next: (athlete) => {
        if (id) this.toast.success('Athlète mis à jour');
        this.router.navigate(['/app/athletes', athlete.id]);
      },
      error: () => this.submitting.set(false),
    });
  }

  /**
   * Création, puis chrono, puis invitation. La fiche existe dès la première étape : un échec
   * ensuite se dit et se rattrape depuis la fiche, il ne doit pas faire créer l'athlète deux fois.
   */
  private create(payload: AthleteRequest): Observable<Athlete> {
    const seconds = this.isVma() ? null : this.referenceValue();
    const distance = this.form.controls.referenceKind.value!;
    /** Vrai si l'étape a réussi, faux sinon, `null` si elle n'avait pas lieu d'être. */
    const attempt = (call: Observable<unknown> | null): Observable<boolean | null> =>
      call ? call.pipe(map(() => true), catchError(() => of(false))) : of(null);

    return this.athleteService.create(payload).pipe(
      switchMap((athlete) =>
        attempt(
          seconds === null
            ? null
            : this.physioService.addPerformance(athlete.id, {
                distance, timeSeconds: seconds, dateSet: null,
              }),
        ).pipe(
          switchMap((timed) =>
            attempt(payload.email && this.canInvite ? this.athleteService.invite(athlete.id) : null).pipe(
              map((invited) => {
                if (timed === false) {
                  this.toast.error('Athlète créé, mais son chrono n’a pas été enregistré. Ajoute-le depuis sa fiche.');
                } else if (invited === false) {
                  this.toast.error('Athlète créé, mais l’invitation n’est pas partie. Relance-la depuis sa fiche.');
                } else {
                  this.toast.success(invited ? `Athlète créé, invitation envoyée à ${payload.email}` : 'Athlète créé');
                }
                return athlete;
              }),
            ),
          ),
        ),
      ),
    );
  }

  private toRequest(): AthleteRequest {
    const v = this.form.getRawValue();
    const blankToNull = (s: string | null) => (s && s.trim() ? s.trim() : null);
    return {
      firstName: v.firstName!,
      lastName: v.lastName!,
      email: blankToNull(v.email),
      birthDate: blankToNull(v.birthDate),
      sex: (blankToNull(v.sex) as AthleteRequest['sex']) ?? null,
      level: (blankToNull(v.level) as AthleteRequest['level']) ?? null,
      hrMax: v.hrMax ?? null,
      hrRest: v.hrRest ?? null,
      vma: (this.isEdit ? v.vma : this.isVma() ? this.referenceValue() : null) ?? null,
      weightKg: v.weightKg ?? null,
      medicalNotes: blankToNull(v.medicalNotes),
      groupId: blankToNull(v.groupId),
      privateAthlete: !!v.privateAthlete,
    };
  }
}
