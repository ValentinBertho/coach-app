import { FormTrap } from '../../shared/forms/form-trap';
import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { environment } from '../../../environments/environment';
import { ProfileSegment } from '../../shared/components/session-profile/session-profile.model';
import { CoachCertification, CoachLinks, CoachOffer } from './coach-profile.service';

/** La séance dessinée en couverture : une forme et ses légendes, jamais une prescription. */
export interface SignatureSession {
  /** Le nom que le coach lui a donné, ou ses efforts (« 6 × 1000 m ») quand elle est automatique. */
  name: string;
  /** Absente pour une séance choisie : la page ne dit pas qu'elle est la plus donnée. */
  caption: string | null;
  note: string | null;
  durationS: number;
  segments: ProfileSegment[];
  parts: { label: string; durationS: number }[];
}

export interface CoachSummary {
  slug: string;
  name: string;
  headline: string | null;
  disciplines: string[];
  specialties: string[];
  specialtyLabels: string[];
  languages: string[];
  city: string | null;
  remote: boolean;
  inPerson: boolean;
  experienceYears: number | null;
  /** Le moins cher ramené au mois ; nul si aucune formule n'a d'équivalent mensuel. */
  fromMonthlyCents: number | null;
  photoUrl: string | null;
  medianResponseHours: number | null;
  /** Faux quand le coach a fermé sa fiche : elle se consulte, elle ne se sollicite plus. */
  acceptingAthletes: boolean;
  /** Absente si le coach l'a masquée, ou s'il n'a encore donné aucune séance dessinable. */
  signatureSession?: SignatureSession | null;
}

/** Le prix d'appel n'y est pas : la page porte les formules, elle le lit chez elles. */
export interface CoachDetail extends Omit<CoachSummary, 'fromMonthlyCents'> {
  bio: string | null;
  /**
   * Part des demandes auxquelles ce coach a répondu, en pourcentage.
   *
   * C'est ici que pèse le silence : une demande laissée expirer compte au dénominateur et pas au
   * numérateur. Nul tant que l'échantillon est trop mince — un chiffre sur une seule demande
   * serait une promesse que rien ne fonde.
   */
  responseRatePercent: number | null;
  levels: string[];
  country: string | null;
  capacityMax: number | null;
  certifications: CoachCertification[];
  /** Toujours vrai : les diplômes sont déclaratifs, et l'écran doit le dire. */
  certificationsDeclared: boolean;
  offers: CoachOffer[];
  /** Les mots d'athlètes que le coach a choisi de publier : un texte, jamais une note. */
  testimonials?: { authorName: string; body: string; date: string }[];
  /** Site et réseaux : sur la fiche seulement, jamais dans la liste. */
  links: CoachLinks | null;
}

/** Les motifs de signalement, alignés sur `CoachReportReason` côté serveur. */
export const REPORT_REASONS: ReadonlyArray<{ value: string; label: string }> = [
  { value: 'FALSE_CREDENTIALS', label: 'Diplôme ou certification inexacte' },
  { value: 'IMPERSONATION', label: "Usurpation d'identité" },
  { value: 'INAPPROPRIATE_CONTENT', label: 'Contenu inapproprié' },
  { value: 'SPAM', label: 'Publicité ou spam' },
  { value: 'DANGEROUS_ADVICE', label: 'Conseils dangereux' },
  { value: 'OTHER', label: 'Autre' },
];

export interface FacetValue {
  value: string;
  label: string;
  count: number;
}

export interface CoachFacets {
  disciplines: FacetValue[];
  specialties: FacetValue[];
  languages: FacetValue[];
  cities: FacetValue[];
  total: number;
  accepting: number;
}

/** Les ordres proposés au visiteur, alignés sur `DirectorySort` côté serveur. */
export type DirectorySort = 'DEFAULT' | 'PRICE' | 'EXPERIENCE' | 'RESPONSE';

export const DIRECTORY_SORTS: ReadonlyArray<{ value: DirectorySort; label: string }> = [
  { value: 'DEFAULT', label: 'Sélection du jour' },
  { value: 'PRICE', label: 'Tarif croissant' },
  { value: 'EXPERIENCE', label: 'Les plus expérimentés' },
  { value: 'RESPONSE', label: 'Réponse la plus rapide' },
];

export interface DirectoryFilters {
  /** Recherche libre : nom, ville, spécialité, mots de la présentation. */
  q?: string | null;
  discipline?: string | null;
  specialty?: string | null;
  language?: string | null;
  city?: string | null;
  remote?: boolean | null;
  maxMonthlyCents?: number | null;
  acceptingOnly?: boolean | null;
}

export interface Page<T> {
  content: T[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}

/**
 * L'annuaire public. Aucune de ces routes ne demande de compte : c'est la vitrine, et la mettre
 * derrière une inscription reviendrait à demander un compte pour savoir s'il y a une raison d'en
 * créer un.
 */
@Injectable({ providedIn: 'root' })
export class CoachDirectoryService {
  private readonly http = inject(HttpClient);
  private readonly base = environment.apiUrl;

  search(
    filters: DirectoryFilters, page = 0, size = 12, sort: DirectorySort = 'DEFAULT',
  ): Observable<Page<CoachSummary>> {
    let params = new HttpParams().set('page', page).set('size', size);
    if (sort !== 'DEFAULT') {
      params = params.set('sort', sort);
    }
    for (const [key, value] of Object.entries(filters)) {
      if (value !== null && value !== undefined && value !== '') {
        params = params.set(key, String(value));
      }
    }
    return this.http.get<Page<CoachSummary>>(`${this.base}/public/coaches`, { params });
  }

  /**
   * Le repli d'une recherche sans résultat.
   *
   * Une route à part, appelée sciemment : glisser ces coachs dans les résultats ferait croire que
   * le filtre a fonctionné.
   */
  suggestions(size = 12): Observable<Page<CoachSummary>> {
    return this.http.get<Page<CoachSummary>>(`${this.base}/public/coach-suggestions`, {
      params: new HttpParams().set('size', size),
    });
  }

  facets(): Observable<CoachFacets> {
    return this.http.get<CoachFacets>(`${this.base}/public/coach-facets`);
  }

  bySlug(slug: string): Observable<CoachDetail> {
    return this.http.get<CoachDetail>(`${this.base}/public/coaches/${slug}`);
  }

  /**
   * Signale une fiche.
   *
   * <p>Aucun jeton n'est exigé, et c'est délibéré côté serveur : demander un compte écarterait le
   * confrère qui reconnaît un diplôme faux et l'ancien athlète parti sans se retourner — ceux qui
   * savent quelque chose. Le serveur lit néanmoins le principal s'il existe.</p>
   *
   * <p>Réponse vide : elle ne renvoie pas l'objet créé, pour ne pas donner au signalant de quoi
   * suivre un arbitrage qui contient des éléments sur le coach.</p>
   */
  report(slug: string, reason: string, details: string, trap?: FormTrap): Observable<void> {
    return this.http.post<void>(
      `${this.base}/public/coaches/${slug}/report`, { reason, details },
      { headers: trap?.headers() });
  }

  photoSrc(photoUrl: string | null): string | null {
    return photoUrl ? `${this.base}${photoUrl}` : null;
  }

  /** « 90 € / mois », ou rien à afficher quand le coach n'annonce pas de tarif mensuel. */
  fromPrice(cents: number | null): string | null {
    return cents === null ? null : `à partir de ${(cents / 100).toLocaleString('fr-FR')} € / mois`;
  }
}
