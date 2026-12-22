import { importProvidersFrom } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideNoopAnimations } from '@angular/platform-browser/animations';
import { LucideAngularModule } from 'lucide-angular';
import { NEVER, of } from 'rxjs';
import { ICONS } from '../../../app.config';
import { Workout } from '../../../core/models/workout.model';
import { AthletePortalService } from '../../../core/services/athlete-portal.service';
import { WorkoutFeedbackSheetComponent } from './workout-feedback-sheet.component';

/** Le débrief : un retour sans effort perçu n'apprend rien au coach, il ne part pas. */
describe('WorkoutFeedbackSheetComponent — effort perçu requis', () => {
  const workout = {
    id: 'w1',
    title: 'Footing 30 min',
    scheduledDate: '2026-12-15',
    status: 'PLANNED',
  } as Workout;
  let portal: jasmine.SpyObj<AthletePortalService>;
  let fixture: ComponentFixture<WorkoutFeedbackSheetComponent>;

  beforeEach(() => {
    portal = jasmine.createSpyObj('AthletePortalService', ['feedback', 'activities', 'checkIn']);
    portal.activities.and.returnValue(of([]));
    portal.checkIn.and.returnValue(NEVER);
    portal.feedback.and.returnValue(of(workout));
    TestBed.configureTestingModule({
      imports: [WorkoutFeedbackSheetComponent],
      providers: [
        provideNoopAnimations(),
        { provide: AthletePortalService, useValue: portal },
        importProvidersFrom(LucideAngularModule.pick(ICONS)),
      ],
    });
    fixture = TestBed.createComponent(WorkoutFeedbackSheetComponent);
    fixture.componentInstance.openFor(workout);
    fixture.detectChanges();
  });

  function click(label: string): void {
    const button = Array.from(document.querySelectorAll('button')).find((b) =>
      b.textContent?.includes(label),
    );
    expect(button).withContext(label).toBeDefined();
    button!.click();
    fixture.detectChanges();
  }

  const alert = () => document.querySelector('.fb__error');

  it('retient un retour vide et montre la question', () => {
    click('Séance réalisée');
    expect(portal.feedback).not.toHaveBeenCalled();
    expect(alert()).not.toBeNull();

    fixture.componentInstance.rpe.set(6);
    fixture.detectChanges();
    expect(alert()).toBeNull();
    click('Séance réalisée');
    expect(portal.feedback).toHaveBeenCalledTimes(1);
  });

  it('demande aussi l’effort d’une séance écourtée', () => {
    click('Écourtée');
    expect(fixture.componentInstance.step()).toBe('debrief');
    fixture.componentInstance.rpe.set(4);
    click('Écourtée');
    expect(fixture.componentInstance.step()).toBe('partial');
  });

  it('ne demande rien pour une séance pas faite', () => {
    click('Pas faite');
    click('Confirmer');
    expect(portal.feedback).toHaveBeenCalledTimes(1);
  });
});
