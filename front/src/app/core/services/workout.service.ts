import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { environment } from '../../../environments/environment';
import { Workout, WorkoutRequest, WorkoutStatus } from '../models/workout.model';
import { WorkoutPrescription, SessionStructure } from '../models/course.model';
import { AuthService } from './auth.service';

/**
 * Séances d'un athlète (calendrier + éditeur). Scoping tenant via clubId courant.
 */
@Injectable({ providedIn: 'root' })
export class WorkoutService {
  private readonly http = inject(HttpClient);
  private readonly auth = inject(AuthService);

  private base(athleteId: string): string {
    return `${environment.apiUrl}/clubs/${this.auth.clubId()}/athletes/${athleteId}/workouts`;
  }

  calendar(athleteId: string, from: string, to: string): Observable<Workout[]> {
    const params = new HttpParams().set('from', from).set('to', to);
    return this.http.get<Workout[]>(this.base(athleteId), { params });
  }

  get(athleteId: string, workoutId: string): Observable<Workout> {
    return this.http.get<Workout>(`${this.base(athleteId)}/${workoutId}`);
  }

  /** Prescription figée (snapshot + cibles calculées en fourchettes) — vue coach. */
  prescription(athleteId: string, workoutId: string): Observable<WorkoutPrescription> {
    return this.http.get<WorkoutPrescription>(`${this.base(athleteId)}/${workoutId}/prescription`);
  }

  /** Adapte la structure (blocs en fourchettes) d'une séance planifiée pour cet athlète. */
  updateStructure(athleteId: string, workoutId: string, structure: SessionStructure): Observable<WorkoutPrescription> {
    return this.http.put<WorkoutPrescription>(`${this.base(athleteId)}/${workoutId}/structure`, structure);
  }

  create(athleteId: string, request: WorkoutRequest): Observable<Workout> {
    return this.http.post<Workout>(this.base(athleteId), request);
  }

  update(athleteId: string, workoutId: string, request: WorkoutRequest): Observable<Workout> {
    return this.http.put<Workout>(`${this.base(athleteId)}/${workoutId}`, request);
  }

  /**
   * Renomme la séance. Volontairement distinct de `update()` : le PUT complet réécrit la séance,
   * et s'en servir pour un simple libellé exposerait la prescription figée à être écrasée.
   */
  /** Couleur de la séance au calendrier ; `null` rend la couleur de son type. */
  recolor(athleteId: string, workoutId: string, color: string | null): Observable<Workout> {
    return this.http.patch<Workout>(`${this.base(athleteId)}/${workoutId}/color`, { color });
  }

  rename(athleteId: string, workoutId: string, title: string): Observable<Workout> {
    return this.http.patch<Workout>(`${this.base(athleteId)}/${workoutId}/title`, { title });
  }

  /**
   * Consignes de la séance pour cet athlète (notes libres + effort attendu). Ne touche ni la
   * structure ni le modèle de bibliothèque. Texte vide = notes effacées, RPE 0 = annonce effacée.
   */
  updateInstructions(
    athleteId: string,
    workoutId: string,
    notes: string,
    targetRpe: number,
  ): Observable<WorkoutPrescription> {
    return this.http.patch<WorkoutPrescription>(
      `${this.base(athleteId)}/${workoutId}/instructions`,
      { notes, targetRpe },
    );
  }

  updateStatus(athleteId: string, workoutId: string, status: WorkoutStatus): Observable<Workout> {
    return this.http.patch<Workout>(`${this.base(athleteId)}/${workoutId}/status`, { status });
  }

  reschedule(athleteId: string, workoutId: string, scheduledDate: string): Observable<Workout> {
    return this.http.patch<Workout>(`${this.base(athleteId)}/${workoutId}/reschedule`, { scheduledDate });
  }

  /** Commentaire du coach sur une séance réalisée (feedback in situ, notifié à l'athlète). */
  setCoachComment(athleteId: string, workoutId: string, comment: string | null): Observable<Workout> {
    return this.http.patch<Workout>(`${this.base(athleteId)}/${workoutId}/coach-comment`, { comment });
  }

  /** Accusé de lecture du retour athlète (file « retours à traiter »). */
  markReviewed(athleteId: string, workoutId: string, reviewed = true): Observable<Workout> {
    const params = new HttpParams().set('reviewed', reviewed);
    return this.http.patch<Workout>(`${this.base(athleteId)}/${workoutId}/reviewed`, null, { params });
  }

  /**
   * Le « vu 👏 » : traite le retour <b>et</b> le fait savoir à l'athlète.
   *
   * Distinct de `markReviewed`, qui reste l'accusé silencieux — celui qu'on pose pour vider sa
   * propre file quand il n'y a rien à dire.
   */
  acknowledge(athleteId: string, workoutId: string): Observable<Workout> {
    return this.http.post<Workout>(`${this.base(athleteId)}/${workoutId}/acknowledge`, null);
  }

  /** Duplique une séance vers une date (glisser + Alt, ou menu contextuel). Renvoie la copie. */
  copy(athleteId: string, workoutId: string, scheduledDate: string): Observable<Workout> {
    return this.http.post<Workout>(`${this.base(athleteId)}/${workoutId}/copy`, { scheduledDate });
  }

  /**
   * Copie ici la séance d'un **autre** athlète (copier-coller de la vue groupe).
   *
   * `athleteId` est la cible : c'est son calendrier qu'on écrit. Les cibles (allures, FC) sont
   * recalculées pour lui côté serveur — recopier celles de la source lui donnerait silencieusement
   * les allures de quelqu'un d'autre.
   */
  copyFrom(athleteId: string, sourceWorkoutId: string, scheduledDate: string): Observable<Workout> {
    return this.http.post<Workout>(`${this.base(athleteId)}/copy-from`, { sourceWorkoutId, scheduledDate });
  }

  /** Accusé de lecture d'une réponse d'athlète sur une séance (sort de l'alerte du cockpit). */
  markReplyRead(athleteId: string, workoutId: string): Observable<Workout> {
    return this.http.post<Workout>(`${this.base(athleteId)}/${workoutId}/reply/read`, null);
  }

  /** Réordonne les séances d'un même jour (glisser-déposer intra-jour). */
  reorder(athleteId: string, date: string, orderedIds: string[]): Observable<void> {
    return this.http.patch<void>(`${this.base(athleteId)}/reorder`, { date, orderedIds });
  }

  /**
   * Retire l'ordre d'une journée : ses séances redeviennent à faire dans n'importe quel ordre.
   *
   * <p>Le pendant de `reorder` : sans lui, un ordre posé par erreur s'afficherait indéfiniment à
   * l'athlète comme une consigne.</p>
   */
  clearOrder(athleteId: string, date: string): Observable<void> {
    const params = new HttpParams().set('date', date);
    return this.http.delete<void>(`${this.base(athleteId)}/order`, { params });
  }

  delete(athleteId: string, workoutId: string): Observable<void> {
    return this.http.delete<void>(`${this.base(athleteId)}/${workoutId}`);
  }

  /**
   * Génère un mésocycle progressif à partir d'une semaine type. Les paramètres de périodisation
   * peuvent venir d'un modèle ({@code mesocycleTemplateId}) ou être fournis directement.
   */
  generateMesocycle(athleteId: string, params: MesocycleParams): Observable<{ created: number }> {
    return this.http.post<{ created: number }>(
      `${this.base(athleteId)}/generate-mesocycle`, params,
    );
  }

  /** Génère le mésocycle pour tout un groupe (semaine source de chaque athlète). */
  generateMesocycleForGroup(groupId: string, params: MesocycleParams): Observable<GroupApplyResult> {
    return this.http.post<GroupApplyResult>(
      `${environment.apiUrl}/clubs/${this.auth.clubId()}/groups/${groupId}/generate-mesocycle`, params,
    );
  }
}

export interface MesocycleParams {
  sourceWeekStart: string;
  firstWeekStart: string;
  mesocycleTemplateId?: string;
  weeks?: number;
  increasePct?: number;
  deloadEvery?: number;
  deloadPct?: number;
}

export interface GroupApplyResult {
  athletes: number;
  skipped: number;
  created: number;
}
