import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { importProvidersFrom } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { LucideAngularModule } from 'lucide-angular';
import { Router, provideRouter } from '@angular/router';
import { ICONS } from '../../../app.config';
import { AnnouncementBannerComponent } from './announcement-banner.component';

const ACCESS_KEY = 'darilab.accessToken';
const USER_KEY = 'darilab.user';

function session(email: string, role: string): void {
  localStorage.setItem(ACCESS_KEY, 'jeton');
  localStorage.setItem(USER_KEY, JSON.stringify({ id: 'u1', email, role, clubId: 'c' }));
}

const ANNOUNCEMENT = {
  id: 'a1',
  title: 'Nouveau : la vue mois',
  body: 'Tout le mois en un écran.',
  linkUrl: '/coach/calendar',
  linkLabel: 'Voir',
};

describe('AnnouncementBannerComponent', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    localStorage.clear();
    TestBed.configureTestingModule({
      imports: [AnnouncementBannerComponent],
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([]),
        importProvidersFrom(LucideAngularModule.pick(ICONS))],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    http.verify();
    localStorage.clear();
  });

  it('montre l’annonce du moment, la marque vue, et suit son lien', () => {
    session('coach@club.fr', 'HEAD_COACH');
    const fixture = TestBed.createComponent(AnnouncementBannerComponent);
    fixture.detectChanges();
    http.expectOne((r) => r.url.endsWith('/announcements/current')).flush(ANNOUNCEMENT);
    http.expectOne((r) => r.url.endsWith('/announcements/a1/seen')).flush(null);
    fixture.detectChanges();

    const el: HTMLElement = fixture.nativeElement;
    expect(el.textContent).toContain('Nouveau : la vue mois');
    const navigate = spyOn(TestBed.inject(Router), 'navigateByUrl').and.resolveTo(true);
    (el.querySelector('.ann__link') as HTMLButtonElement).click();
    http.expectOne((r) => r.url.endsWith('/announcements/a1/click')).flush(null);
    expect(navigate).toHaveBeenCalledWith('/coach/calendar');
  });

  it('se ferme pour de bon', () => {
    session('athlete@club.fr', 'ATHLETE');
    const fixture = TestBed.createComponent(AnnouncementBannerComponent);
    fixture.detectChanges();
    http.expectOne((r) => r.url.endsWith('/announcements/current')).flush(ANNOUNCEMENT);
    http.expectOne((r) => r.url.endsWith('/seen')).flush(null);
    fixture.detectChanges();

    (fixture.nativeElement.querySelector('.ann__close') as HTMLButtonElement).click();
    http.expectOne((r) => r.url.endsWith('/announcements/a1/dismiss')).flush(null);
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('.ann')).toBeNull();
  });

  it('ne demande rien quand il n’y a rien à montrer', () => {
    session('coach@club.fr', 'COACH');
    const fixture = TestBed.createComponent(AnnouncementBannerComponent);
    fixture.detectChanges();
    http.expectOne((r) => r.url.endsWith('/announcements/current')).flush(null, { status: 204, statusText: 'No Content' });
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('.ann')).toBeNull();
  });

  it('reste muet pour un administrateur', () => {
    session('admin@club.fr', 'PLATFORM_ADMIN');
    const fixture = TestBed.createComponent(AnnouncementBannerComponent);
    fixture.detectChanges();
    http.expectNone((r) => r.url.endsWith('/announcements/current'));
  });

  it('pose la question NPS : la note part au clic, le mot est facultatif', () => {
    session('coach@club.fr', 'HEAD_COACH');
    const fixture = TestBed.createComponent(AnnouncementBannerComponent);
    fixture.detectChanges();
    http.expectOne((r) => r.url.endsWith('/announcements/current'))
      .flush({ id: 'n1', title: 'Recommanderais-tu Darilab ?', body: null, linkUrl: null, linkLabel: null, kind: 'NPS' });
    http.expectOne((r) => r.url.endsWith('/announcements/n1/seen')).flush(null);
    fixture.detectChanges();

    const el: HTMLElement = fixture.nativeElement;
    const buttons = el.querySelectorAll<HTMLButtonElement>('.nps__n');
    expect(buttons.length).toBe(11);
    buttons[9].click();
    const score = http.expectOne((r) => r.url.endsWith('/announcements/n1/answer'));
    expect(score.request.body).toEqual({ score: 9, comment: null });
    score.flush(null);
    fixture.detectChanges();

    const input = el.querySelector('#nps-comment') as HTMLInputElement;
    input.value = 'Le calendrier';
    input.dispatchEvent(new Event('input'));
    (el.querySelector('.nps__comment') as HTMLFormElement).dispatchEvent(new Event('submit'));
    const comment = http.expectOne((r) => r.url.endsWith('/announcements/n1/answer'));
    expect(comment.request.body).toEqual({ score: 9, comment: 'Le calendrier' });
    comment.flush(null);
    fixture.detectChanges();
    expect(el.textContent).toContain('Merci pour ta réponse');
  });
});
