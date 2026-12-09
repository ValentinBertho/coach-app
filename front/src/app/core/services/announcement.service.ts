import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable, map } from 'rxjs';
import { environment } from '../../../environments/environment';

/** Annonce publiée par l'équipe, telle que l'app l'affiche. */
export interface Announcement {
  id: string;
  title: string;
  body: string | null;
  linkUrl: string | null;
  linkLabel: string | null;
  /** INFO : titre, texte, lien. NPS : la question « recommanderais-tu… » notée de 0 à 10. */
  kind?: 'INFO' | 'NPS';
}

@Injectable({ providedIn: 'root' })
export class AnnouncementService {
  private readonly http = inject(HttpClient);
  private readonly base = `${environment.apiUrl}/announcements`;

  /** L'annonce à montrer, ou `null` (204) quand il n'y en a pas. */
  current(): Observable<Announcement | null> {
    return this.http
      .get<Announcement | null>(`${this.base}/current`, { observe: 'response' })
      .pipe(map((r) => (r.status === 204 ? null : r.body)));
  }

  /** Note NPS de 0 à 10, avec un mot facultatif. Répondre à nouveau remplace la note. */
  answer(id: string, score: number, comment?: string | null): Observable<void> {
    return this.http.post<void>(`${this.base}/${id}/answer`, { score, comment: comment || null });
  }

  mark(id: string, what: 'seen' | 'click' | 'dismiss'): Observable<void> {
    return this.http.post<void>(`${this.base}/${id}/${what}`, {});
  }
}
