import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { importProvidersFrom } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { LucideAngularModule } from 'lucide-angular';
import { provideServiceWorker } from '@angular/service-worker';
import { ICONS } from '../../app.config';
import { AuthService } from '../../core/services/auth.service';
import { GettingStarted } from '../../core/services/coach-dashboard.service';
import { CoachDayComponent } from './coach-day.component';

/** « Ma journée » est l'accueil du coach : elle doit s'afficher, avec ou sans guide de démarrage. */
describe('Ma journée', () => {
  let fixture: ComponentFixture<CoachDayComponent>;

  const alert = (athleteId: string, athleteName: string, title: string) => ({
    athleteId, athleteName, title, detail: '', discipline: 'ROUTE', severity: 'ORANGE', type: 'FATIGUE',
    action: { code: 'MESSAGE', label: 'Lui écrire', link: '/x' },
  });

  function render(alerts: unknown[], gettingStarted: GettingStarted | null): string {
    TestBed.configureTestingModule({
      imports: [CoachDayComponent],
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting(),
        provideServiceWorker('ngsw-worker.js', { enabled: false }), importProvidersFrom(LucideAngularModule.pick(ICONS))],
    });
    spyOn(TestBed.inject(AuthService), 'clubId').and.returnValue('club');
    fixture = TestBed.createComponent(CoachDayComponent);
    const http = TestBed.inject(HttpTestingController);
    for (let pass = 0; pass < 3; pass++) {
      fixture.detectChanges();
      for (const r of http.match(() => true)) {
        if (r.cancelled) continue;
        r.flush(r.request.url.endsWith('/dashboard/alerts') ? alerts
          : r.request.url.endsWith('/dashboard') ? { gettingStarted } : []);
      }
    }
    fixture.detectChanges();
    return fixture.nativeElement.textContent.replace(/\s+/g, ' ');
  }

  it('montre une ligne par athlète à voir, et les séances du jour', () => {
    const text = render(
      [alert('1', 'Julie Martin', 'Fatigue signalée'), alert('1', 'Julie Martin', 'Charge en hausse')], null);
    expect(fixture.nativeElement.querySelectorAll('.cd-see').length).toBe(1);
    expect(text).toContain('Aussi : charge en hausse.');
    expect(text).toContain('La journée');
    expect(text).not.toContain('Trois étapes');
  });

  it('ne montre que les étapes à un coach sans athlète', () => {
    const text = render([], { athleteId: null, athleteName: null, reference: false, sessionPlanned: false });
    expect(text).toContain('Trois étapes pour démarrer');
    expect(text).not.toContain('La journée');
  });

  it('garde la journée sous les étapes dès le premier athlète', () => {
    const text = render([], { athleteId: '1', athleteName: 'Zoé', reference: false, sessionPlanned: false });
    expect(text).toContain('Trois étapes pour démarrer');
    expect(text).toContain('La journée');
  });
});
