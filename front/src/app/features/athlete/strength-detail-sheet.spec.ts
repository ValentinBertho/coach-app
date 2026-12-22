import { registerLocaleData } from '@angular/common';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import localeFr from '@angular/common/locales/fr';
import { LOCALE_ID, importProvidersFrom } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideNoopAnimations } from '@angular/platform-browser/animations';
import { Router, provideRouter } from '@angular/router';
import { ChevronDown, ChevronUp, LucideAngularModule, Move, Play, X } from 'lucide-angular';
import { ScheduledStrength } from '../../core/models/strength.model';
import { toIsoDate } from '../../core/utils/iso-date';
import { StrengthDetailSheetComponent } from './strength-detail-sheet.component';

registerLocaleData(localeFr);

/** Lire son renfo à l'avance : le contenu s'affiche, la saisie n'est offerte que le jour même. */
describe('strength-detail-sheet', () => {
  let fixture: ComponentFixture<StrengthDetailSheetComponent>;
  let http: HttpTestingController;

  function inDays(n: number): string {
    const d = new Date();
    d.setDate(d.getDate() + n);
    return toIsoDate(d);
  }

  function session(over: Partial<ScheduledStrength> = {}): ScheduledStrength {
    return {
      id: 's1', athleteId: 'a1', sourceSessionId: null, title: 'Force bas du corps',
      scheduledDate: inDays(5), originalDate: null, movedByAthlete: false, completed: false,
      sessionFatigue: null, sessionPain: null, ...over,
    };
  }

  const squat = {
    calculated: {
      blocks: [{
        block: { id: 'b1', blockType: 'PRINCIPAL', format: 'CLASSIQUE', exercises: [] },
        exercises: [{
          item: { exerciseId: 'e1', exerciseName: 'Squat', prescription: { sets: 4, repsFixed: 5 } },
          charge: { kgMin: 60, kgMax: 65 },
        }],
      }],
    },
  };

  const text = () => (fixture.nativeElement as HTMLElement).textContent ?? '';
  const button = (label: string) =>
    Array.from((fixture.nativeElement as HTMLElement).querySelectorAll('button'))
      .find((b) => b.textContent?.includes(label));

  function show(s: ScheduledStrength): void {
    fixture.componentInstance.show(s);
    fixture.detectChanges();
  }
  function answer(id = 's1', body: object = squat): void {
    http.expectOne((r) => r.url.endsWith(`/pp/scheduled/${id}/prescription`)).flush(body);
    http.expectOne((r) => r.url.endsWith(`/pp/scheduled/${id}/exercises`)).flush([{
      id: 'e1', name: 'Squat', videoUrl: null, imageUrl: null,
      instructions: 'Descends sous la parallèle.', technicalNotes: null, contraindications: null,
    }]);
    fixture.detectChanges();
  }

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]), provideHttpClient(), provideHttpClientTesting(),
        provideNoopAnimations(),
        importProvidersFrom(LucideAngularModule.pick({ ChevronDown, ChevronUp, Move, Play, X })),
        { provide: LOCALE_ID, useValue: 'fr' },
      ],
    });
    fixture = TestBed.createComponent(StrengthDetailSheetComponent);
    http = TestBed.inject(HttpTestingController);
    fixture.detectChanges();
  });

  it('montre exercices et charges plusieurs jours avant, sans proposer de démarrer', () => {
    show(session());
    answer();

    expect(text()).toContain('Squat');
    expect(text()).toContain('60');
    expect(button('Démarrer')).toBeUndefined();
  });

  it('déplie « Comment faire » à la demande', () => {
    show(session());
    answer();
    expect(text()).not.toContain('Descends sous la parallèle.');

    button('Comment faire')!.click();
    fixture.detectChanges();

    expect(text()).toContain('Descends sous la parallèle.');
  });

  it('ouvre le mode séance le jour même', () => {
    const navigate = spyOn(TestBed.inject(Router), 'navigate').and.resolveTo(true);
    show(session({ scheduledDate: inDays(0) }));
    answer();

    button('Démarrer')!.click();

    expect(navigate).toHaveBeenCalledWith(['/athlete/session', 's1']);
  });

  it('ne propose pas de recommencer une séance déjà réalisée', () => {
    show(session({ scheduledDate: inDays(0), completed: true }));
    answer();

    expect(button('Démarrer')).toBeUndefined();
  });

  it('garde le déplacement à portée', () => {
    const moved: string[] = [];
    fixture.componentInstance.move.subscribe((s) => moved.push(s.id));
    show(session());
    answer();

    button('Déplacer')!.click();

    expect(moved).toEqual(['s1']);
    expect(fixture.componentInstance.open()).toBeFalse();
  });

  it('dit l\'échec et permet de réessayer', () => {
    show(session());
    http.expectOne((r) => r.url.endsWith('/prescription'))
      .flush(null, { status: 500, statusText: 'KO' });
    http.expectOne((r) => r.url.endsWith('/exercises')).flush([]);
    fixture.detectChanges();

    button('Réessayer')!.click();
    fixture.detectChanges();
    answer();

    expect(text()).toContain('Squat');
  });

  it('ignore la réponse tardive d\'une séance qu\'on a quittée', () => {
    show(session());
    show(session({ id: 's2', title: 'Gainage' }));
    answer('s1');
    expect(text()).not.toContain('Squat');

    answer('s2');
    expect(text()).toContain('Squat');
  });
});
