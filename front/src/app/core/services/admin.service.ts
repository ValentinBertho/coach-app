import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { environment } from '../../../environments/environment';
import { Athlete, AthleteRequest, PageResponse } from '../models/athlete.model';
import { AthleteStatus } from '../models/athlete.model';
import {
  AdminErrorEvent,
  AdminErrorSummary,
  AdminPageUsage,
  AdminUserPageRow,
  ErrorEventSource,
  ErrorEventStatus,
  AdminAthlete,
  AdminAuditAction,
  AdminAuditEntry,
  AdminAuditScopeOption,
  AdminOverview,
  AdminPlatform,
  AdminSearchResult,
  AdminStats,
  AdminUser,
  AdminUserCreateRequest,
  AdminUserDetail,
  AdminUserUpdateRequest,
  ClubAdmin,
  ClubDetailAdmin,
  ClubOfferRequest,
  ClubHealth,
  RelationNote,
  RelationPanel,
  RelationReminder,
  RelationTagCount,
  RelationTagged,
  RelationTarget,
  RelationTemplate,
  TimelineItem,
  CockpitFeedItem,
  CockpitHealth,
  CockpitKpis,
  CockpitMetric,
  CockpitTasks,
  ClubRequest,
  ClubStatus,
  ActivationFunnel,
  AdminAnnouncement,
  AppVersions,
  AutoNudges,
  GrowthHistory,
  NpsResult,
  SignupSources,
  Adoption,
  AnnouncementRequest,
  ApiTimings,
  CoachAtRisk,
  CoachUnplanned,
  FeedbackRate,
  PilotageDigest,
  RetentionCohorts,
  SyncHealth,
  InvitationAdmin,
  InvitationLink,
  MailLogEntry,
  MailStats,
  StravaSubscription,
  StravaWebhookState,
  UserStatus,
  InboxContactOption,
  InboxDetail,
  InboxFilter,
  InboxStartRequest,
  InboxStatus,
  InboxSummary,
} from '../models/admin.model';
import { User, UserRole } from '../models/user.model';

/** Back office d'administration (PLATFORM_ADMIN). Appelle /admin/**. */
@Injectable({ providedIn: 'root' })
export class AdminService {
  private readonly http = inject(HttpClient);
  private readonly base = `${environment.apiUrl}/admin`;

  // --- Pilotage ---
  /** Compteurs bruts historiques. `overview()` les remplace à l'écran ; la route reste servie. */
  stats(): Observable<AdminStats> {
    return this.http.get<AdminStats>(`${this.base}/stats`);
  }

  /** Tableau de bord : anomalies actionnables, photographie, dynamique, intégrations, journal. */
  overview(): Observable<AdminOverview> {
    return this.http.get<AdminOverview>(`${this.base}/overview`);
  }

  /** Recherche globale : un compte, un club ou un athlète, sans choisir l'onglet d'avance. */
  search(q: string): Observable<AdminSearchResult> {
    return this.http.get<AdminSearchResult>(`${this.base}/search`, {
      params: new HttpParams().set('q', q),
    });
  }

  // --- Hub de pilotage : usage des écrans, erreurs ---
  /** Temps actif par écran et par compte sur `days` jours (1 à 90). */
  pageUsage(days: number): Observable<AdminPageUsage> {
    return this.http.get<AdminPageUsage>(`${this.base}/usage/pages`, {
      params: new HttpParams().set('days', days),
    });
  }

  /** Les écrans d'un compte. */
  userPageUsage(userId: string, days = 30): Observable<AdminUserPageRow[]> {
    return this.http.get<AdminUserPageRow[]>(`${this.base}/users/${userId}/page-usage`, {
      params: new HttpParams().set('days', days),
    });
  }

  errors(
    status: ErrorEventStatus | null,
    source: ErrorEventSource | null,
    page = 0,
  ): Observable<PageResponse<AdminErrorEvent>> {
    let params = new HttpParams().set('page', page).set('size', 30);
    if (status) params = params.set('status', status);
    if (source) params = params.set('source', source);
    return this.http.get<PageResponse<AdminErrorEvent>>(`${this.base}/errors`, { params });
  }

  errorSummary(): Observable<AdminErrorSummary> {
    return this.http.get<AdminErrorSummary>(`${this.base}/errors/summary`);
  }

  updateError(id: string, status: ErrorEventStatus, note?: string | null): Observable<AdminErrorEvent> {
    return this.http.patch<AdminErrorEvent>(`${this.base}/errors/${id}`, { status, note });
  }

  // --- Hub de pilotage : indicateurs, santé technique, résumé, annonces ---
  funnel(days = 90): Observable<ActivationFunnel> {
    return this.http.get<ActivationFunnel>(`${this.base}/insights/funnel`, {
      params: new HttpParams().set('days', days),
    });
  }
  cohorts(role: 'ALL' | 'COACH' | 'ATHLETE', weeks = 12): Observable<RetentionCohorts> {
    return this.http.get<RetentionCohorts>(`${this.base}/insights/cohorts`, {
      params: new HttpParams().set('role', role).set('weeks', weeks),
    });
  }
  adoption(days = 30): Observable<Adoption> {
    return this.http.get<Adoption>(`${this.base}/insights/adoption`, {
      params: new HttpParams().set('days', days),
    });
  }
  coachesAtRisk(): Observable<CoachAtRisk[]> {
    return this.http.get<CoachAtRisk[]>(`${this.base}/insights/at-risk`);
  }
  unplannedAthletes(): Observable<CoachUnplanned[]> {
    return this.http.get<CoachUnplanned[]>(`${this.base}/insights/unplanned`);
  }
  feedbackRate(days = 30): Observable<FeedbackRate> {
    return this.http.get<FeedbackRate>(`${this.base}/insights/feedback`, {
      params: new HttpParams().set('days', days),
    });
  }
  syncHealth(): Observable<SyncHealth> {
    return this.http.get<SyncHealth>(`${this.base}/tech/sync`);
  }
  apiTimings(days = 7): Observable<ApiTimings> {
    return this.http.get<ApiTimings>(`${this.base}/tech/timings`, {
      params: new HttpParams().set('days', days),
    });
  }
  digestPreview(): Observable<PilotageDigest> {
    return this.http.get<PilotageDigest>(`${this.base}/digest/preview`);
  }
  /** Envoie tout de suite le résumé hebdomadaire à l'administrateur connecté. */
  sendDigest(): Observable<void> {
    return this.http.post<void>(`${this.base}/digest/send`, {});
  }
  /** Versions du front en circulation, appareils, comptes restés en arrière. */
  appVersions(days = 30): Observable<AppVersions> {
    return this.http.get<AppVersions>(`${this.base}/tech/versions`, { params: { days } });
  }

  // --- Croissance ---
  growthHistory(weeks = 26): Observable<GrowthHistory> {
    return this.http.get<GrowthHistory>(`${this.base}/growth/history`, { params: { weeks } });
  }

  snapshotNow(): Observable<GrowthHistory> {
    return this.http.post<GrowthHistory>(`${this.base}/growth/history/snapshot`, {});
  }

  signupSources(days = 90): Observable<SignupSources> {
    return this.http.get<SignupSources>(`${this.base}/growth/sources`, { params: { days } });
  }

  autoNudges(): Observable<AutoNudges> {
    return this.http.get<AutoNudges>(`${this.base}/growth/nudges`);
  }

  setAutoNudges(enabled: boolean): Observable<AutoNudges> {
    return this.http.put<AutoNudges>(`${this.base}/growth/nudges`, { enabled });
  }

  announcementNps(id: string): Observable<NpsResult> {
    return this.http.get<NpsResult>(`${this.base}/announcements/${id}/nps`);
  }

  announcements(): Observable<AdminAnnouncement[]> {
    return this.http.get<AdminAnnouncement[]>(`${this.base}/announcements`);
  }
  createAnnouncement(body: AnnouncementRequest): Observable<AdminAnnouncement> {
    return this.http.post<AdminAnnouncement>(`${this.base}/announcements`, body);
  }
  updateAnnouncement(id: string, body: AnnouncementRequest): Observable<AdminAnnouncement> {
    return this.http.put<AdminAnnouncement>(`${this.base}/announcements/${id}`, body);
  }
  deleteAnnouncement(id: string): Observable<void> {
    return this.http.delete<void>(`${this.base}/announcements/${id}`);
  }

  /** Configuration de l'instance, en lecture seule et sans aucune valeur de secret. */
  platform(): Observable<AdminPlatform> {
    return this.http.get<AdminPlatform>(`${this.base}/platform`);
  }

  // --- Journal d'audit ---
  audit(
    opts: {
      action?: string;
      /** Famille d'actions : administration, sécurité, données personnelles, coaching. */
      scope?: string;
      targetType?: string;
      actorUserId?: string;
      targetId?: string;
      days?: number;
      q?: string;
      page?: number;
      size?: number;
    } = {},
  ): Observable<PageResponse<AdminAuditEntry>> {
    let params = new HttpParams().set('page', opts.page ?? 0).set('size', opts.size ?? 50);
    if (opts.action) params = params.set('action', opts.action);
    if (opts.scope) params = params.set('scope', opts.scope);
    if (opts.targetType) params = params.set('targetType', opts.targetType);
    if (opts.actorUserId) params = params.set('actorUserId', opts.actorUserId);
    if (opts.targetId) params = params.set('targetId', opts.targetId);
    if (opts.days) params = params.set('days', opts.days);
    if (opts.q) params = params.set('q', opts.q);
    return this.http.get<PageResponse<AdminAuditEntry>>(`${this.base}/audit`, { params });
  }

  auditActions(): Observable<AdminAuditAction[]> {
    return this.http.get<AdminAuditAction[]>(`${this.base}/audit/actions`);
  }

  /** Familles du journal, pour le filtre de portée. */
  auditScopes(): Observable<AdminAuditScopeOption[]> {
    return this.http.get<AdminAuditScopeOption[]>(`${this.base}/audit/scopes`);
  }

  // --- E-mails ---
  /** Consommation d'e-mails : plafonds, histogramme quotidien, répartition par nature. */
  mailStats(days = 30): Observable<MailStats> {
    return this.http.get<MailStats>(`${this.base}/mail/stats`, {
      params: new HttpParams().set('days', days),
    });
  }

  /** Journal des envois, du plus récent au plus ancien. */
  mailLog(page = 0, size = 50): Observable<PageResponse<MailLogEntry>> {
    return this.http.get<PageResponse<MailLogEntry>>(`${this.base}/mail/log`, {
      params: new HttpParams().set('page', page).set('size', size),
    });
  }

  // --- Relation client ---
  relationPanel(type: RelationTarget, id: string): Observable<RelationPanel> {
    return this.http.get<RelationPanel>(`${this.base}/relations/${type}/${id}`);
  }
  addRelationNote(type: RelationTarget, id: string, body: string): Observable<RelationNote> {
    return this.http.post<RelationNote>(`${this.base}/relations/${type}/${id}/notes`, { body });
  }
  deleteRelationNote(noteId: string): Observable<void> {
    return this.http.delete<void>(`${this.base}/relations/notes/${noteId}`);
  }
  addRelationTag(type: RelationTarget, id: string, tag: string): Observable<void> {
    return this.http.put<void>(`${this.base}/relations/${type}/${id}/tags/${encodeURIComponent(tag)}`, {});
  }
  removeRelationTag(type: RelationTarget, id: string, tag: string): Observable<void> {
    return this.http.delete<void>(`${this.base}/relations/${type}/${id}/tags/${encodeURIComponent(tag)}`);
  }
  addRelationReminder(type: RelationTarget, id: string, dueOn: string, body: string): Observable<RelationReminder> {
    return this.http.post<RelationReminder>(`${this.base}/relations/${type}/${id}/reminders`, { dueOn, body });
  }
  setReminderDone(reminderId: string, done: boolean): Observable<void> {
    return this.http.patch<void>(`${this.base}/relations/reminders/${reminderId}`, {}, {
      params: new HttpParams().set('done', done),
    });
  }
  deleteReminder(reminderId: string): Observable<void> {
    return this.http.delete<void>(`${this.base}/relations/reminders/${reminderId}`);
  }
  openReminders(): Observable<RelationReminder[]> {
    return this.http.get<RelationReminder[]>(`${this.base}/relations/reminders`);
  }
  relationTags(): Observable<RelationTagCount[]> {
    return this.http.get<RelationTagCount[]>(`${this.base}/relations/tags`);
  }
  suggestedTags(): Observable<string[]> {
    return this.http.get<string[]>(`${this.base}/relations/tags/suggested`);
  }
  tagged(tag: string): Observable<RelationTagged[]> {
    return this.http.get<RelationTagged[]>(`${this.base}/relations/tagged`, { params: new HttpParams().set('tag', tag) });
  }
  // --- Messagerie ---------------------------------------------------------------------------
  inboxStatus(): Observable<InboxStatus> {
    return this.http.get<InboxStatus>(`${this.base}/inbox/status`);
  }
  inboxUnread(): Observable<{ count: number }> {
    return this.http.get<{ count: number }>(`${this.base}/inbox/unread`);
  }
  inboxConversations(filter: InboxFilter, q = ''): Observable<InboxSummary[]> {
    let params = new HttpParams().set('filter', filter);
    if (q.trim()) params = params.set('q', q.trim());
    return this.http.get<InboxSummary[]>(`${this.base}/inbox/conversations`, { params });
  }
  inboxConversation(id: string): Observable<InboxDetail> {
    return this.http.get<InboxDetail>(`${this.base}/inbox/conversations/${id}`);
  }
  inboxStart(request: InboxStartRequest): Observable<InboxDetail> {
    return this.http.post<InboxDetail>(`${this.base}/inbox/conversations`, request);
  }
  inboxReply(id: string, body: string): Observable<InboxDetail> {
    return this.http.post<InboxDetail>(`${this.base}/inbox/conversations/${id}/messages`, { body });
  }
  inboxRetry(messageId: string): Observable<InboxDetail> {
    return this.http.post<InboxDetail>(`${this.base}/inbox/messages/${messageId}/retry`, {});
  }
  inboxSetStatus(id: string, status: 'OPEN' | 'ARCHIVED'): Observable<void> {
    return this.http.patch<void>(`${this.base}/inbox/conversations/${id}`, null, { params: { status } });
  }
  inboxMarkUnread(id: string): Observable<void> {
    return this.http.patch<void>(`${this.base}/inbox/conversations/${id}`, null, { params: { unread: 'true' } });
  }
  inboxDelete(id: string): Observable<void> {
    return this.http.delete<void>(`${this.base}/inbox/conversations/${id}`);
  }
  inboxContacts(q: string): Observable<InboxContactOption[]> {
    return this.http.get<InboxContactOption[]>(`${this.base}/inbox/contacts`, { params: { q } });
  }
  inboxForClubRequest(requestId: string): Observable<InboxSummary[]> {
    return this.http.get<InboxSummary[]>(`${this.base}/inbox/club-requests/${requestId}`);
  }
  inboxForUser(userId: string): Observable<InboxSummary[]> {
    return this.http.get<InboxSummary[]>(`${this.base}/inbox/users/${userId}`);
  }

  emailTemplates(): Observable<RelationTemplate[]> {
    return this.http.get<RelationTemplate[]>(`${this.base}/relations/templates`);
  }
  sendUserEmail(userId: string, subject: string, body: string): Observable<RelationNote> {
    return this.http.post<RelationNote>(`${this.base}/users/${userId}/email`, { subject, body });
  }
  userTimeline(userId: string): Observable<TimelineItem[]> {
    return this.http.get<TimelineItem[]>(`${this.base}/users/${userId}/timeline`);
  }
  clubsHealth(): Observable<ClubHealth[]> {
    return this.http.get<ClubHealth[]>(`${this.base}/clubs/health`);
  }
  clubHealth(id: string): Observable<ClubHealth> {
    return this.http.get<ClubHealth>(`${this.base}/clubs/${id}/health`);
  }

  // --- Cockpit ---
  // Un appel par bloc du tableau de bord : un bloc en échec n'emporte pas les autres.
  cockpitKpis(): Observable<CockpitKpis> {
    return this.http.get<CockpitKpis>(`${this.base}/cockpit/kpis`);
  }
  setCockpitTarget(metric: CockpitMetric, value: number): Observable<void> {
    return this.http.put<void>(`${this.base}/cockpit/targets/${metric}`, { value });
  }
  clearCockpitTarget(metric: CockpitMetric): Observable<void> {
    return this.http.delete<void>(`${this.base}/cockpit/targets/${metric}`);
  }
  cockpitHealth(): Observable<CockpitHealth> {
    return this.http.get<CockpitHealth>(`${this.base}/cockpit/health`);
  }
  cockpitTasks(): Observable<CockpitTasks> {
    return this.http.get<CockpitTasks>(`${this.base}/cockpit/tasks`);
  }
  cockpitFeed(hours = 48): Observable<CockpitFeedItem[]> {
    return this.http.get<CockpitFeedItem[]>(`${this.base}/cockpit/feed`, {
      params: new HttpParams().set('hours', hours),
    });
  }

  // --- Webhook Strava ---
  // Un abonnement par application Strava, posé une fois par environnement : il n'a rien à faire
  // dans un démarrage automatique (prod et préprod se voleraient le flux), d'où ces trois appels.
  stravaWebhook(): Observable<StravaWebhookState> {
    return this.http.get<StravaWebhookState>(`${this.base}/strava/webhook`);
  }
  createStravaWebhook(): Observable<StravaSubscription> {
    return this.http.post<StravaSubscription>(`${this.base}/strava/webhook`, {});
  }
  deleteStravaWebhook(id: number): Observable<{ deleted: boolean }> {
    return this.http.delete<{ deleted: boolean }>(`${this.base}/strava/webhook/${id}`);
  }

  // --- Clubs ---
  clubs(q?: string, page = 0, status?: ClubStatus, size?: number): Observable<PageResponse<ClubAdmin>> {
    let params = new HttpParams().set('page', page);
    if (q) params = params.set('q', q);
    if (status) params = params.set('status', status);
    if (size) params = params.set('size', size);
    return this.http.get<PageResponse<ClubAdmin>>(`${this.base}/clubs`, { params });
  }
  club(id: string): Observable<ClubAdmin> {
    return this.http.get<ClubAdmin>(`${this.base}/clubs/${id}`);
  }
  /** Fiche club : composition, activité, et aperçu d'impact avant suppression. */
  clubDetail(id: string): Observable<ClubDetailAdmin> {
    return this.http.get<ClubDetailAdmin>(`${this.base}/clubs/${id}/detail`);
  }
  createClub(body: ClubRequest): Observable<ClubAdmin> {
    return this.http.post<ClubAdmin>(`${this.base}/clubs`, body);
  }
  updateClub(id: string, body: ClubRequest): Observable<ClubAdmin> {
    return this.http.put<ClubAdmin>(`${this.base}/clubs/${id}`, body);
  }
  /** Offre du club (essai, pilote, gratuit, payant) : renvoie la fiche à jour. */
  updateClubOffer(id: string, body: ClubOfferRequest): Observable<ClubDetailAdmin> {
    return this.http.put<ClubDetailAdmin>(`${this.base}/clubs/${id}/offer`, body);
  }
  deleteClub(id: string): Observable<void> {
    return this.http.delete<void>(`${this.base}/clubs/${id}`);
  }

  // --- Users ---
  users(
    opts: {
      role?: UserRole;
      status?: UserStatus;
      clubId?: string;
      /** `false` = comptes bloqués sur leur e-mail de confirmation. */
      verified?: boolean;
      q?: string;
      page?: number;
    } = {},
  ): Observable<PageResponse<AdminUser>> {
    let params = new HttpParams().set('page', opts.page ?? 0);
    if (opts.role) params = params.set('role', opts.role);
    // Le filtre existait côté serveur depuis toujours ; le front ne l'envoyait jamais, si bien
    // que la liste des statuts affichée à l'écran ne filtrait rien.
    if (opts.status) params = params.set('status', opts.status);
    if (opts.clubId) params = params.set('clubId', opts.clubId);
    if (opts.verified !== undefined) params = params.set('verified', opts.verified);
    if (opts.q) params = params.set('q', opts.q);
    return this.http.get<PageResponse<AdminUser>>(`${this.base}/users`, { params });
  }
  user(id: string): Observable<AdminUser> {
    return this.http.get<AdminUser>(`${this.base}/users/${id}`);
  }
  /** Fiche complète : vérification, activité, clubs, appareils, historique d'administration. */
  userDetail(id: string): Observable<AdminUserDetail> {
    return this.http.get<AdminUserDetail>(`${this.base}/users/${id}/detail`);
  }
  createUser(body: AdminUserCreateRequest): Observable<AdminUser> {
    return this.http.post<AdminUser>(`${this.base}/users`, body);
  }

  /**
   * Ouvre une session au nom de cet utilisateur (impersonation), pour voir l'application comme lui.
   *
   * <p>Le jeton rendu n'a pas de rafraîchissement : la session dure le temps d'un jeton d'accès,
   * après quoi l'écran ramène l'administrateur sur son propre compte. Chaque ouverture est
   * consignée au journal d'audit.</p>
   */
  impersonate(id: string): Observable<{ accessToken: string; expiresIn: number; user: User }> {
    return this.http.post<{ accessToken: string; expiresIn: number; user: User }>(
      `${this.base}/users/${id}/impersonate`, {});
  }

  updateUser(id: string, body: AdminUserUpdateRequest): Observable<AdminUser> {
    return this.http.put<AdminUser>(`${this.base}/users/${id}`, body);
  }
  /** Suspend le compte ET ferme ses sessions en cours. */
  suspendUser(id: string, reason?: string): Observable<AdminUser> {
    return this.http.post<AdminUser>(`${this.base}/users/${id}/suspend`, { reason: reason ?? null });
  }
  reactivateUser(id: string): Observable<AdminUser> {
    return this.http.post<AdminUser>(`${this.base}/users/${id}/reactivate`, {});
  }
  /** Ferme toutes les sessions sans suspendre : « j'ai perdu mon téléphone ». */
  /** Retire le second facteur d'un autre administrateur (téléphone et codes de secours perdus). */
  resetMfa(id: string): Observable<AdminUser> {
    return this.http.post<AdminUser>(`${this.base}/users/${id}/reset-mfa`, {});
  }

  /** Rattrapage d'un changement de coach : profil, montres et calendrier passé ramenés. */
  recoverCoachingData(id: string, shareWithCurrentCoach: boolean): Observable<unknown> {
    return this.http.post(`${this.base}/users/${id}/recover-coaching-data`, {},
      { params: { shareWithCurrentCoach } });
  }

  revokeSessions(id: string): Observable<AdminUser> {
    return this.http.post<AdminUser>(`${this.base}/users/${id}/revoke-sessions`, {});
  }
  /** Envoie un lien de réinitialisation. L'admin ne choisit ni ne voit le mot de passe. */
  sendPasswordReset(id: string): Observable<void> {
    return this.http.post<void>(`${this.base}/users/${id}/password-reset`, {});
  }
  resendVerification(id: string): Observable<void> {
    return this.http.post<void>(`${this.base}/users/${id}/resend-verification`, {});
  }
  deleteUser(id: string): Observable<void> {
    return this.http.delete<void>(`${this.base}/users/${id}`);
  }
  /** Rattache un club additionnel à un coach (modèle multi-club). */
  addUserClub(id: string, clubId: string): Observable<AdminUser> {
    return this.http.put<AdminUser>(`${this.base}/users/${id}/clubs/${clubId}`, {});
  }
  removeUserClub(id: string, clubId: string): Observable<AdminUser> {
    return this.http.delete<AdminUser>(`${this.base}/users/${id}/clubs/${clubId}`);
  }

  // --- Athletes ---
  athletes(
    opts: { clubId?: string; status?: AthleteStatus; q?: string; page?: number } = {},
  ): Observable<PageResponse<AdminAthlete>> {
    let params = new HttpParams().set('page', opts.page ?? 0);
    if (opts.clubId) params = params.set('clubId', opts.clubId);
    if (opts.status) params = params.set('status', opts.status);
    if (opts.q) params = params.set('q', opts.q);
    return this.http.get<PageResponse<AdminAthlete>>(`${this.base}/athletes`, { params });
  }
  athlete(id: string): Observable<Athlete> {
    return this.http.get<Athlete>(`${this.base}/athletes/${id}`);
  }
  updateAthlete(id: string, body: AthleteRequest): Observable<Athlete> {
    return this.http.put<Athlete>(`${this.base}/athletes/${id}`, body);
  }
  deleteAthlete(id: string): Observable<void> {
    return this.http.delete<void>(`${this.base}/athletes/${id}`);
  }

  // --- Invitations ---
  invitations(page = 0): Observable<PageResponse<InvitationAdmin>> {
    const params = new HttpParams().set('page', page);
    return this.http.get<PageResponse<InvitationAdmin>>(`${this.base}/invitations`, { params });
  }
  revokeInvitation(athleteId: string): Observable<void> {
    return this.http.delete<void>(`${this.base}/invitations/${athleteId}`);
  }
  /** Régénère le lien et le renvoie : une invitation expirée n'avait aucune issue avant. */
  resendInvitation(athleteId: string): Observable<InvitationLink> {
    return this.http.post<InvitationLink>(`${this.base}/invitations/${athleteId}/resend`, {});
  }
}
