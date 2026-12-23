import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { SignatureSettings } from '../../core/services/coach-profile.service';
import { CoachSignatureComponent } from './coach-signature.component';

/** La séance en couverture : elle existe sans rien faire, et le coach voit ce qu'il change. */
describe('séance en couverture — ce que le coach voit et choisit', () => {
  const segments = [{ durationS: 1200, level: 2 as const }, { durationS: 240, level: 4 as const }];
  const base: SignatureSettings = {
    hidden: false, templateId: null, note: null,
    automatic: { name: '6 × 1000 m', caption: null, note: null, durationS: 4080, segments, parts: [] },
    choices: [{ id: 't1', name: 'Mes six mille', useCount: 3, durationS: 3600, segments }],
  };

  function start(settings: Partial<SignatureSettings> = {}) {
    TestBed.configureTestingModule({
      imports: [CoachSignatureComponent],
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    });
    const http = TestBed.inject(HttpTestingController);
    const fixture = TestBed.createComponent(CoachSignatureComponent);
    fixture.detectChanges();
    http.expectOne((r) => r.url.endsWith('/signature')).flush({ ...base, ...settings });
    fixture.detectChanges();
    return { http, fixture, host: fixture.nativeElement as HTMLElement };
  }

  it('montre d’elle-même la séance la plus donnée', () => {
    const { host } = start();
    expect(host.querySelector('.cs__night')!.textContent).toContain('6 × 1000 m');
    expect(host.querySelector('#cs-note')).withContext('un mot se met sur une séance choisie').toBeNull();
  });

  it('enregistre la séance choisie et son mot', () => {
    const { http, fixture, host } = start();
    const select = host.querySelector('#cs-template') as HTMLSelectElement;
    select.value = 't1';
    select.dispatchEvent(new Event('change'));
    fixture.detectChanges();
    expect(host.querySelector('.cs__night')!.textContent).toContain('Mes six mille');

    const note = host.querySelector('#cs-note') as HTMLTextAreaElement;
    note.value = ' Je commence par elle. ';
    note.dispatchEvent(new Event('input'));
    fixture.detectChanges();
    host.querySelector<HTMLButtonElement>('.cs__acts button')!.click();
    const req = http.expectOne((r) => r.method === 'PUT');
    expect(req.request.body).toEqual({ templateId: 't1', note: 'Je commence par elle.', hidden: false });
  });

  it('dit pourquoi rien ne s’affiche tant qu’aucune séance n’a été donnée', () => {
    expect(start({ automatic: null, choices: [] }).host.textContent).toContain('dès que tu en auras planifié une');
  });
});
