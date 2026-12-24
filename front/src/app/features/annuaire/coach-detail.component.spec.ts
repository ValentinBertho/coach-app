import { importProvidersFrom } from '@angular/core';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, Router, convertToParamMap, provideRouter } from '@angular/router';
import { LucideAngularModule } from 'lucide-angular';
import { ICONS } from '../../app.config';
import { CoachDetail } from '../../core/services/coach-directory.service';
import { readRequestDraft } from '../../core/utils/request-draft';
import { CoachDetailComponent } from './coach-detail.component';

/**
 * La fiche publique d'un coach.
 *
 * <p>Deux choses s'y jouent qui n'ont pas la même nature, et ces tests fixent les deux : ce que la
 * page <b>affirme</b> — des signaux mesurés, jamais un chiffre inventé sur un échantillon d'un —
 * et ce qu'elle <b>permet de contester</b>, puisque les diplômes y sont publiés sans avoir été
 * vérifiés.</p>
 */
describe('fiche publique d’un coach', () => {
  let fixture: ComponentFixture<CoachDetailComponent>;
  let http: HttpTestingController;

  const base: CoachDetail = {
    slug: 'marie-dupont',
    name: 'Marie Dupont',
    headline: 'Coach route et trail',
    disciplines: ['ROUTE'],
    specialties: ['MARATHON'],
    specialtyLabels: ['Marathon'],
    languages: ['fr'],
    city: 'Lyon',
    remote: true,
    inPerson: false,
    experienceYears: 12,
    photoUrl: null,
    medianResponseHours: null,
    acceptingAthletes: true,
    bio: 'Une présentation.',
    responseRatePercent: null,
    levels: [],
    country: 'FR',
    capacityMax: null,
    certifications: [],
    certificationsDeclared: true,
    offers: [],
    links: null,
  };

  /** Les paramètres de l'adresse, lus à la création de l'écran. */
  const query: Record<string, string> = {};

  beforeEach(() => {
    // La page change selon qu'on est connecté : partir d'un visiteur sans session.
    localStorage.clear();
    sessionStorage.clear();
    delete query['via'];
    TestBed.configureTestingModule({
      imports: [CoachDetailComponent],
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        importProvidersFrom(LucideAngularModule.pick(ICONS)),
        {
          provide: ActivatedRoute,
          useValue: {
            snapshot: {
              paramMap: convertToParamMap({ slug: 'marie-dupont' }),
              queryParamMap: convertToParamMap(query),
            },
          },
        },
      ],
    });
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(CoachDetailComponent);
  });

  afterEach(() => http.verify());

  function start(coach: Partial<CoachDetail> = {}): HTMLElement {
    fixture.detectChanges();
    http.expectOne((r) => r.url.includes('/public/coaches/marie-dupont'))
      .flush({ ...base, ...coach });
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  /**
   * Le signal se tait plutôt que de mentir.
   *
   * <p>Le serveur renvoie {@code null} tant que l'échantillon est trop mince, et la page doit s'en
   * accommoder sans afficher « répond en 0 h » ni un pourcentage vide. Un chiffre bâti sur une
   * seule demande serait une promesse que rien ne fonde.</p>
   */
  it('n’affiche aucun délai de réponse tant que le serveur n’en donne pas', () => {
    const host = start();
    expect(host.querySelector('.cd__signals')).withContext('rien à dire, donc rien').toBeNull();
  });

  /** Une médiane observée se dit prudemment, et se lit comme on la dirait à voix haute. */
  it('formule le délai de réponse en langage courant', () => {
    const host = start({ medianResponseHours: 36, responseRatePercent: 80 });
    const signals = host.querySelector('.cd__signals')!.textContent!;
    expect(signals).withContext('36 h se comprend moins vite que « deux jours »')
      .toContain('moins de 2 jours');
    expect(signals).toContain('80 %');
  });

  /** Une réponse en dix minutes ne s'annonce pas « en 0 h ». */
  it('dit « moins d’une heure » plutôt qu’un zéro', () => {
    const host = start({ medianResponseHours: 1 });
    expect(host.querySelector('.cd__signals')!.textContent).toContain("moins d'une heure");
  });

  /**
   * Le recours qui rend tenable la publication de diplômes non vérifiés.
   *
   * <p>Sans connexion : celui qui reconnaît un diplôme faux n'a aucune raison d'avoir un compte,
   * et l'exiger reviendrait à n'écouter que les clients.</p>
   */
  it('laisse un visiteur non connecté signaler la fiche', () => {
    const host = start();

    const details = host.querySelector('#report-details') as HTMLTextAreaElement;
    details.value = 'Ce coach affiche un diplôme qu’il n’a pas, je suis formateur dans ce cursus.';
    details.dispatchEvent(new Event('input'));
    fixture.detectChanges();

    (host.querySelector('.cd__report button') as HTMLButtonElement).click();

    const sent = http.expectOne((r) => r.url.endsWith('/public/coaches/marie-dupont/report'));
    expect(sent.request.method).toBe('POST');
    expect(sent.request.body.reason)
      .withContext('le premier motif de la liste est le motif par défaut')
      .toBe('FALSE_CREDENTIALS');
    expect(sent.request.headers.has('Authorization'))
      .withContext('aucun jeton n’est exigé')
      .toBeFalse();
    sent.flush(null);
    fixture.detectChanges();

    expect(host.querySelector('.cd__reported')).withContext('le formulaire cède la place').toBeTruthy();
  });

  /**
   * Une case cochée sans explication ne se traite pas.
   *
   * <p>Le serveur refuse déjà un texte trop court ; le bouton le refuse aussi, pour que le
   * visiteur l'apprenne avant d'envoyer plutôt qu'après.</p>
   */
  it('refuse d’envoyer un signalement sans explication', () => {
    const host = start();
    const button = host.querySelector('.cd__report button') as HTMLButtonElement;
    expect(button.disabled).withContext('un texte vide ne dit rien').toBeTrue();

    const details = host.querySelector('#report-details') as HTMLTextAreaElement;
    details.value = 'pas sérieux';
    details.dispatchEvent(new Event('input'));
    fixture.detectChanges();
    expect(button.disabled).withContext('onze caractères non plus').toBeTrue();
  });

  /** Le titre et l'Open Graph sont posés pour le jour où un pré-rendu existera. */
  it('renseigne le titre de la page avec le nom du coach', () => {
    start();
    expect(document.title).toContain('Marie Dupont');
  });

  /**
   * Les liens d'un coach mènent hors de la plateforme : ils s'ouvrent à part, sans donner à la
   * page d'en face de prise sur celle-ci, et un réseau non renseigné ne laisse pas de lien mort.
   */
  it('affiche les liens renseignés, et seulement eux, ouverts à part', () => {
    const host = start({
      links: { website: null, instagram: 'https://instagram.com/marie', strava: null, youtube: null },
    });
    const anchors = Array.from(host.querySelectorAll<HTMLAnchorElement>('.cd__link'));
    expect(anchors.length).toBe(1);
    expect(anchors[0].textContent).toContain('Instagram');
    expect(anchors[0].getAttribute('href')).toBe('https://instagram.com/marie');
    expect(anchors[0].target).toBe('_blank');
    expect(anchors[0].rel).toContain('noopener');
  });

  it('ne montre aucun bloc de liens quand le coach n’en a pas', () => {
    expect(start().querySelector('.cd__links')).toBeNull();
  });

  const offers = [
    { id: 'o1', name: 'Suivi mensuel', description: null, amountCents: 9000, currency: 'EUR',
      periodicity: 'MONTHLY' as const, suffix: '/ mois', monthlyEquivalentCents: 9000, active: true, position: 0 },
    { id: 'o2', name: 'Séance de groupe', description: null, amountCents: 1500, currency: 'EUR',
      periodicity: 'PER_SESSION' as const, suffix: 'la séance', monthlyEquivalentCents: null, active: true, position: 1 },
  ];

  /** La couverture : la séance dessinée, sa durée, et le prix sans faire défiler. */
  it('ouvre sur la séance signature et le prix', () => {
    const host = start({
      offers,
      signatureSession: {
        name: '6 × 1000 m', caption: 'La séance que Marie donne le plus souvent', note: null, durationS: 4080,
        segments: [{ durationS: 1200, level: 2 }, { durationS: 240, level: 4 }],
        parts: [{ label: '20 min', durationS: 1200 }, { label: '6 × 1000 m', durationS: 2880 }],
      },
    });
    const cover = host.querySelector('.cd__cover')!;
    expect(cover.querySelectorAll('rect').length).toBeGreaterThan(1);
    expect(cover.textContent).toContain('1 h 08');
    expect(cover.textContent).toContain('À distance, 90 € par mois');
  });

  /** Un coach qui débute n'a encore donné aucune séance : sa page tient sans le dessin. */
  it('garde sa couverture sans séance à dessiner', () => {
    const host = start({ signatureSession: null });
    expect(host.querySelector('.cd__session')).toBeNull();
    expect(host.querySelector('h1')!.textContent).toContain('Marie Dupont');
  });

  /** Le visiteur arrivé par le lien du coach n'est pas envoyé voir ses concurrents. */
  it('ne propose les autres coachs qu’au visiteur venu de l’annuaire', () => {
    expect(start().querySelector('a[href="/coachs"]')).not.toBeNull();
    query['via'] = 'lien';
    fixture = TestBed.createComponent(CoachDetailComponent);
    expect(start().querySelector('a[href="/coachs"]')).toBeNull();
  });

  /** Ce qui est écrit sur la page suit le visiteur jusqu'à l'inscription, hors de l'adresse. */
  it('emporte la formule et le message vers l’inscription', () => {
    const go = spyOn(TestBed.inject(Router), 'navigate');
    const host = start({ offers });
    const form = host.querySelector('#demande form') as HTMLFormElement;
    const field = host.querySelector('#cd-message') as HTMLTextAreaElement;

    form.dispatchEvent(new Event('submit'));
    fixture.detectChanges();
    expect(go).not.toHaveBeenCalled();
    expect(host.querySelector('#cd-message-error')).withContext('le refus dit quoi faire').not.toBeNull();

    (host.querySelectorAll('.cd__offer input')[1] as HTMLInputElement).click();
    field.value = 'Un premier marathon en avril, 48 min sur 10 km.';
    field.dispatchEvent(new Event('input'));
    form.dispatchEvent(new Event('submit'));

    expect(go).toHaveBeenCalledWith(['/inscription-athlete'], { queryParams: { coach: 'marie-dupont' } });
    expect(readRequestDraft('marie-dupont')).toEqual({
      slug: 'marie-dupont', offerId: 'o2', message: 'Un premier marathon en avril, 48 min sur 10 km.',
    });
  });

  it('retire le formulaire quand le coach ne prend plus personne', () => {
    const host = start({ acceptingAthletes: false, offers });
    expect(host.querySelector('#demande')).toBeNull();
    expect(host.textContent).toContain("Ne prend plus de nouveaux athlètes");
  });
});
