import { importProvidersFrom } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { LucideAngularModule } from 'lucide-angular';
import { ICONS } from '../../app.config';
import { Workout } from '../../core/models/workout.model';
import { WorkoutTemplate } from '../../core/models/workout-template.model';
import { CalendarComponent } from './calendar.component';

/**
 * La ligne « Tout le groupe » : elle ne répondait qu'au glisser-déposer, et rien de ce qu'on y
 * faisait ne s'annulait. On part ici du clic dans la page, pas des méthodes.
 */
describe('calendrier — ligne « Tout le groupe »', () => {
  let fixture: ComponentFixture<CalendarComponent>;
  let component: CalendarComponent;
  let http: HttpTestingController;
  let day: string;

  const seance = (id: string, athleteId: string): Workout =>
    ({ id, athleteId, scheduledDate: day, title: 'Seuil 3x8', type: 'THRESHOLD', status: 'PLANNED', steps: [] }) as unknown as Workout;
  const el = () => fixture.nativeElement as HTMLElement;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]), provideHttpClient(), provideHttpClientTesting(),
        importProvidersFrom(LucideAngularModule.pick(ICONS)),
      ],
    });
    fixture = TestBed.createComponent(CalendarComponent);
    component = fixture.componentInstance;
    http = TestBed.inject(HttpTestingController);
    fixture.componentRef.setInput('athleteId', 'marc');
    fixture.detectChanges();
    component.scopeMode.set('group');
    component.selectedGroupId = 'g1';
    day = component.groupDates()[2].date;
    component.groupRows.set(['marc', 'julie'].map((a) => ({
      athleteId: a, firstName: a, lastName: 'T', canWrite: true, workouts: [seance(`w-${a}`, a)], strength: [],
    })));
    fixture.detectChanges();
  });

  it('un clic sur « + tout le groupe » ouvre la planification, et la séance choisie va à chacun', () => {
    (el().querySelectorAll('.gg-all-hint')[2] as HTMLElement).click();
    fixture.detectChanges();
    expect(el().querySelector('#picker-title')!.textContent).toContain('Tout le groupe');

    component.scheduleTemplateOn({ id: 't1', name: 'Footing' } as WorkoutTemplate);
    const req = http.expectOne((r) => r.url.endsWith('/groups/g1/schedule'));
    expect(req.request.body).toEqual({ date: day, templateId: 't1', strengthSessionId: null });
    req.flush({ athletes: 2, skipped: 0, created: 2,
      sessions: [{ athleteId: 'marc', id: 'n1' }, { athleteId: 'julie', id: 'n2' }] });

    // Un geste, une annulation : elle retire les deux séances.
    expect(component.canUndo()).toBe(true);
    component.undoLast();
    http.expectOne((r) => r.method === 'DELETE' && r.url.endsWith('/marc/workouts/n1'));
    http.expectOne((r) => r.method === 'DELETE' && r.url.endsWith('/julie/workouts/n2'));
  });

  it('montre la séance commune une seule fois, et la déplace chez tous', () => {
    const chips = el().querySelectorAll<HTMLElement>('.gg-chip--all');
    expect(chips.length).toBe(1);
    expect(chips[0].textContent).toContain('tout le groupe');
    chips[0].click();
    fixture.detectChanges();
    // Le clic sur la séance n'ouvre pas la fenêtre de planification de la case.
    expect(component.pickerDate()).toBeNull();
    expect(el().querySelector('.ctx-menu')!.textContent).toContain('Modifier pour tout le groupe');

    const target = component.groupDates()[4].date;
    component.ctxGroupSessionMove(target);
    for (const a of ['marc', 'julie']) {
      const req = http.expectOne((r) => r.url.endsWith(`/${a}/workouts/w-${a}/reschedule`));
      expect(req.request.body.scheduledDate).toBe(target);
      req.flush({});
    }
    expect(component.groupRows().every((r) => r.workouts[0].scheduledDate === target)).toBe(true);
    expect(component.canUndo()).toBe(true);
  });

  it('remet en place la séance de l’athlète chez qui le déplacement est refusé', () => {
    const target = component.groupDates()[4].date;
    component.moveGroupSession(component.groupSessionsByDate().get(day)![0], target);
    http.expectOne((r) => r.url.includes('/marc/workouts/w-marc/reschedule')).flush({});
    http.expectOne((r) => r.url.includes('/julie/workouts/w-julie/reschedule'))
      .flush(null, { status: 500, statusText: 'KO' });
    expect(component.groupRows().map((r) => r.workouts[0].scheduledDate)).toEqual([target, day]);
  });

  it('sur la séance d’un athlète, propose « lui seulement » et « tout le groupe »', () => {
    const r = component.groupRows()[1];
    component.openGroupChipMenu(r, r.workouts[0], new MouseEvent('contextmenu'));
    fixture.detectChanges();
    const menu = el().querySelector('.ctx-menu')!.textContent!;
    expect(menu).toContain('Modifier pour julie seulement');
    expect(menu).toContain('Modifier pour tout le groupe');
  });
});
