import { importProvidersFrom } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { LucideAngularModule } from 'lucide-angular';
import { of, throwError } from 'rxjs';
import { ICONS } from '../../app.config';
import { Athlete, AthleteInvitation } from '../../core/models/athlete.model';
import { Performance } from '../../core/models/physio.model';
import { AthleteService } from '../../core/services/athlete.service';
import { AuthService } from '../../core/services/auth.service';
import { PhysioService } from '../../core/services/physio.service';
import { ToastService } from '../../core/services/toast.service';
import { TrainingGroupService } from '../../core/services/training-group.service';
import { AthleteFormComponent } from './athlete-form.component';

/** Créer un athlète en quatre champs, dont celui qui lui donne ses allures. */
describe('AthleteFormComponent — création', () => {
  let fixture: ComponentFixture<AthleteFormComponent>;
  let form: AthleteFormComponent;
  let athletes: jasmine.SpyObj<AthleteService>;
  let physio: jasmine.SpyObj<PhysioService>;
  let toast: jasmine.SpyObj<ToastService>;
  let navigate: jasmine.Spy;

  let emailVerified: boolean;

  function setUp(verified = true): void {
    emailVerified = verified;
    athletes = jasmine.createSpyObj('AthleteService', ['create', 'invite']);
    athletes.create.and.returnValue(of({ id: 'a1' } as Athlete));
    athletes.invite.and.returnValue(of({} as AthleteInvitation));
    physio = jasmine.createSpyObj('PhysioService', ['addPerformance']);
    physio.addPerformance.and.returnValue(of({} as Performance));
    toast = jasmine.createSpyObj('ToastService', ['success', 'error']);
    TestBed.configureTestingModule({
      imports: [AthleteFormComponent],
      providers: [
        provideRouter([]),
        importProvidersFrom(LucideAngularModule.pick(ICONS)),
        { provide: AthleteService, useValue: athletes },
        { provide: PhysioService, useValue: physio },
        { provide: ToastService, useValue: toast },
        { provide: AuthService, useValue: { currentUser: () => ({ emailVerified }) } },
        { provide: TrainingGroupService, useValue: { list: () => of([]) } },
      ],
    });
    navigate = spyOn(TestBed.inject(Router), 'navigate').and.resolveTo(true);
    fixture = TestBed.createComponent(AthleteFormComponent);
    form = fixture.componentInstance;
    fixture.detectChanges();
    form.form.patchValue({ firstName: 'Léa', lastName: 'Martin' });
  }

  beforeEach(() => setUp());

  it('n’invite pas tant que le coach n’a pas confirmé sa propre adresse', () => {
    TestBed.resetTestingModule();
    setUp(false);
    form.form.patchValue({ email: 'lea@example.com' });
    expect(form.submitLabel()).toBe('Créer l’athlète');
    form.submit();
    expect(athletes.create).toHaveBeenCalled();
    expect(athletes.invite).not.toHaveBeenCalled();
  });

  it('enregistre le chrono puis envoie l’invitation', () => {
    form.form.patchValue({ email: 'lea@example.com', referenceKind: 'D10KM', reference: '45:30' });
    expect(form.submitLabel()).toBe('Créer et inviter');
    form.submit();
    expect(physio.addPerformance).toHaveBeenCalledWith('a1', {
      distance: 'D10KM', timeSeconds: 2730, dateSet: null,
    });
    expect(athletes.invite).toHaveBeenCalledWith('a1');
    expect(navigate).toHaveBeenCalledWith(['/app/athletes', 'a1']);
  });

  it('comprend « 1h42 » et « 45\'30 »', () => {
    form.form.patchValue({ referenceKind: 'SEMI', reference: '1h42' });
    form.submit();
    expect(physio.addPerformance.calls.mostRecent().args[1].timeSeconds).toBe(6120);
    form.form.patchValue({ referenceKind: 'D10KM', reference: "45'30" });
    form.submit();
    expect(physio.addPerformance.calls.mostRecent().args[1].timeSeconds).toBe(2730);
  });

  it('envoie la VMA avec la fiche, virgule comprise', () => {
    form.form.patchValue({ referenceKind: 'VMA', reference: '15,5' });
    form.submit();
    expect(athletes.create.calls.mostRecent().args[0].vma).toBe(15.5);
    expect(physio.addPerformance).not.toHaveBeenCalled();
    expect(athletes.invite).not.toHaveBeenCalled();
  });

  it('retient un chrono improbable au lieu de créer des allures fausses', () => {
    form.form.patchValue({ referenceKind: 'D10KM', reference: '4:55' });
    form.submit();
    expect(athletes.create).not.toHaveBeenCalled();
    expect(form.referenceError()).toContain('45:30');
  });

  it('crée l’athlète sans chrono ni e-mail', () => {
    form.submit();
    expect(athletes.create).toHaveBeenCalledTimes(1);
    expect(form.submitLabel()).toBe('Créer l’athlète');
  });

  it('dit que l’invitation n’est pas partie, sans perdre la fiche', () => {
    athletes.invite.and.returnValue(throwError(() => new Error('mail')));
    form.form.patchValue({ email: 'lea@example.com' });
    form.submit();
    expect(toast.error).toHaveBeenCalled();
    expect(navigate).toHaveBeenCalledWith(['/app/athletes', 'a1']);
  });
});
