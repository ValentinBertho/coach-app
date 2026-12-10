import { UserRole } from './user.model';
import { AthleteLevel, AthleteStatus } from './athlete.model';

export type ClubStatus = 'ACTIVE' | 'SUSPENDED';
export type UserStatus = 'ACTIVE' | 'INVITED' | 'SUSPENDED';

/** Compteurs bruts historiques (`GET /admin/stats`). Conservés : des PWA en cache les appellent. */
export interface AdminStats {
  clubs: number;
  headCoaches: number;
  coaches: number;
  athletes: number;
  pendingInvitations: number;
  workouts: number;
  activities: number;
}

// ---------------------------------------------------------------------------
// Pilotage
// ---------------------------------------------------------------------------

export type SignalSeverity = 'CRITICAL' | 'WARNING' | 'INFO';

/**
 * Une anomalie actionnable. Le tableau de bord n'affiche que ce qui appelle une décision :
 * un écran d'administration se regarde une minute par jour, pas dix.
 */
export interface AdminSignal {
  key: string;
  severity: SignalSeverity;
  title: string;
  detail: string;
  actionLabel: string | null;
  actionRoute: string | null;
  value: number;
}

export type IntegrationStatus = 'OK' | 'WARNING' | 'OFF';

export interface AdminIntegration {
  key: string;
  label: string;
  status: IntegrationStatus;
  detail: string;
  count: number;
}

export interface AdminCounts {
  clubs: number;
  clubsActive: number;
  clubsSuspended: number;
  users: number;
  admins: number;
  headCoaches: number;
  coaches: number;
  athleteAccounts: number;
  usersSuspended: number;
  usersUnverified: number;
  athletes: number;
  athletesActive: number;
  athletesPaused: number;
  athletesArchived: number;
  pendingInvitations: number;
  workouts: number;
  activities: number;
}

export interface AdminGrowth {
  newUsers7d: number;
  newUsers30d: number;
  newClubs30d: number;
  newAthletes30d: number;
}

export interface AdminEngagement {
  activeUsers24h: number;
  activeUsers7d: number;
  activeUsers30d: number;
  activities7d: number;
  workoutsPlanned7d: number;
  workoutsCompleted7d: number;
  adminActions7d: number;
}

export interface AdminOverview {
  signals: AdminSignal[];
  counts: AdminCounts;
  growth: AdminGrowth;
  engagement: AdminEngagement;
  integrations: AdminIntegration[];
  recentActions: AdminAuditEntry[];
}

// ---------------------------------------------------------------------------
// Journal d'audit
// ---------------------------------------------------------------------------

export type AuditTargetType =
  | 'USER' | 'CLUB' | 'ATHLETE' | 'INVITATION' | 'TRAINING_PLAN' | 'PLATFORM';

/**
 * Famille d'actions du journal. Le journal ne regardait que le back-office ; il consigne
 * désormais aussi ce que font les utilisateurs (connexions, mots de passe, consentements santé,
 * exports, athlètes créés ou archivés). La portée est ce qui permet de lire l'un sans l'autre.
 */
export type AuditScope = 'ADMINISTRATION' | 'SECURITY' | 'PRIVACY' | 'COACHING';

export interface AdminAuditEntry {
  id: string;
  actorUserId: string | null;
  actorEmail: string | null;
  /**
   * Rôle de l'acteur **au moment du geste**, pas celui qu'il a aujourd'hui. Optionnel : les
   * entrées antérieures à sa mise en place ne le portent pas, et une PWA peut tourner sur un
   * front qui l'ignore (cf. Claude.md §4 bis).
   */
  actorRole?: string | null;
  /**
   * Administrateur réellement aux commandes, quand le geste vient d'une session **empruntée**.
   * Nul dans le cas normal — et c'est bien le cas normal.
   */
  impersonatorUserId?: string | null;
  impersonatorEmail?: string | null;
  action: string;
  actionLabel: string;
  sensitive: boolean;
  /**
   * Famille du geste. Optionnel : les fronts en cache l'ignorent, et une entrée servie par un
   * back antérieur ne la porte pas (cf. Claude.md §4 bis).
   */
  scope?: AuditScope | null;
  scopeLabel?: string | null;
  targetType: AuditTargetType;
  targetTypeLabel: string;
  targetId: string | null;
  targetLabel: string | null;
  summary: string | null;
  ipAddress: string | null;
  /** Navigateur de l'appel. Enregistré depuis l'origine, affiché depuis seulement maintenant. */
  userAgent?: string | null;
  requestMethod?: string | null;
  requestPath?: string | null;
  occurredAt: string;
}

export interface AdminAuditAction {
  value: string;
  label: string;
  sensitive: boolean;
  /** Famille de l'action, pour regrouper la liste déroulante. Optionnel (§4 bis). */
  scope?: AuditScope | null;
  scopeLabel?: string | null;
}

/** Une famille du journal, telle que servie par `/admin/audit/scopes`. */
export interface AdminAuditScopeOption {
  value: AuditScope;
  label: string;
}

// ---------------------------------------------------------------------------
// Recherche globale
// ---------------------------------------------------------------------------

export interface AdminSearchHit {
  id: string;
  title: string;
  subtitle: string | null;
  badge: string | null;
  route: string;
}

export interface AdminSearchResult {
  query: string;
  users: AdminSearchHit[];
  usersTotal: number;
  clubs: AdminSearchHit[];
  clubsTotal: number;
  athletes: AdminSearchHit[];
  athletesTotal: number;
}

// ---------------------------------------------------------------------------
// Clubs
// ---------------------------------------------------------------------------

export interface ClubAdmin {
  id: string;
  name: string;
  slug: string;
  status: ClubStatus;
  createdAt: string;
}

export interface ClubRequest {
  name: string;
  status?: ClubStatus;
}

export interface ClubMemberAdmin {
  id: string;
  fullName: string;
  email: string;
  role: UserRole;
  roleLabel: string;
  status: UserStatus;
  primaryClub: boolean;
  lastSeenAt: string | null;
}

/** Fiche club, aperçu d'impact de suppression compris. */
export interface ClubDetailAdmin {
  id: string;
  name: string;
  slug: string;
  status: ClubStatus;
  createdAt: string;
  coaches: number;
  athletes: number;
  athletesActive: number;
  athletesPaused: number;
  athletesArchived: number;
  pendingInvitations: number;
  workouts: number;
  activities: number;
  activities30d: number;
  deviceConnections: number;
  lastActivityDate: string | null;
  members: ClubMemberAdmin[];
  /** Offre commerciale, réglée à la main depuis la fiche. */
  offer?: ClubOffer;
  offerLabel?: string;
  offerEndsAt?: string | null;
  offerNote?: string | null;
}

export type ClubOffer = 'TRIAL' | 'PILOT' | 'FREE' | 'PAID';

export const CLUB_OFFER_LABELS: Record<ClubOffer, string> = {
  TRIAL: 'Essai',
  PILOT: 'Pilote',
  FREE: 'Gratuit',
  PAID: 'Payant',
};

export interface ClubOfferRequest {
  offer: ClubOffer;
  endsAt: string | null;
  note: string | null;
}

// ---------------------------------------------------------------------------
// Utilisateurs
// ---------------------------------------------------------------------------

export interface ClubRef {
  id: string;
  name: string;
}

export interface AdminUser {
  id: string;
  email: string;
  fullName: string;
  role: UserRole;
  status: UserStatus;
  clubId: string | null;
  clubName: string | null;
  athleteId: string | null;
  createdAt: string;
  /** Champs ajoutés côté serveur : optionnels, des PWA tournent encore sur l'ancien front. */
  additionalClubs?: ClubRef[];
  emailVerified?: boolean;
  lastSeenAt?: string | null;
  lastLoginAt?: string | null;
  invitePending?: boolean;
  /** Montres branchées (STRAVA, GARMIN, COROS), toutes fiches du compte confondues. */
  watchProviders?: string[] | null;
}

/** Fiche compte : tout ce qu'un ticket de support demande, en un seul appel. */
export interface AdminUserDetail {
  id: string;
  email: string;
  fullName: string;
  role: UserRole;
  status: UserStatus;
  clubId: string | null;
  clubName: string | null;
  athleteId: string | null;
  additionalClubs: ClubRef[];
  emailVerified: boolean;
  invitePending: boolean;
  inviteExpiresAt: string | null;
  termsAcceptedAt: string | null;
  lastLoginAt: string | null;
  lastSeenAt: string | null;
  passwordChangedAt: string | null;
  sessionsInvalidatedAt: string | null;
  hasPassword: boolean;
  /** Faux pour un compte athlète créé par lien magique : aucun e-mail ne peut lui parvenir. */
  realEmail: boolean;
  pushSubscriptions: number;
  coachedAthletes: number;
  createdAt: string;
  history: AdminAuditEntry[];
  /**
   * Comment ce compte se sert de l'application. Optionnel : une PWA peut tourner sur un front
   * antérieur au champ (cf. Claude.md §4 bis).
   */
  usage?: AdminUserUsage | null;
}

// ---------------------------------------------------------------------------
// Usage d'un compte — « avec quoi », « ce qui peut l'atteindre », « signes de vie »
// ---------------------------------------------------------------------------

export interface AdminUserUsage {
  client: {
    /** Mobile · Tablette · Ordinateur · Inconnu, dérivé du dernier User-Agent vu. */
    platform: string;
    os: string | null;
    browser: string | null;
    /** Version du front que ce compte faisait tourner à sa dernière visite. */
    appVersion: string | null;
    /** Version servie par le serveur, pour la comparaison. */
    latestAppVersion: string | null;
    /** Les deux diffèrent : un service worker qui n'a pas repris la main. */
    outdated: boolean;
    userAgent: string | null;
  };
  notifications: {
    pushEnabled: boolean;
    emailEnabled: boolean;
    emailVerified: boolean;
    mutedCategories: string[];
    devices: number;
    /** La seule question qui compte : un push peut-il réellement arriver ? */
    reachable: boolean;
    lastPushSuccessAt: string | null;
    deviceList: {
      platform: string;
      os: string | null;
      browser: string | null;
      since: string | null;
      lastSuccessAt: string | null;
    }[];
  };
  watch: {
    connected: boolean;
    provider: string | null;
    connectedAt: string | null;
    lastImportAt: string | null;
    /** Strava a-t-il accordé l'écriture ? Distinct du consentement coché dans Darilab. */
    canRenameOnProvider: boolean;
    renameOptIn: boolean;
    /** Une ligne par fournisseur branché (Strava, Garmin, COROS). Absent sur un ancien serveur. */
    connections?: AdminWatchConnection[];
  };
  engagement: {
    lastLoginAt: string | null;
    lastSeenAt: string | null;
    /** Nuls pour un coach : il n'a ni séances ni sorties, la question ne se pose pas. */
    sessionsCompleted30d: number | null;
    activitiesImported30d: number | null;
    lastFeedbackAt: string | null;
  };
}

export interface AdminUserCreateRequest {
  email: string;
  password: string;
  fullName: string;
  role: UserRole;
  clubId?: string | null;
}

export interface AdminUserUpdateRequest {
  fullName?: string;
  role?: UserRole;
  status?: UserStatus;
  clubId?: string | null;
}

// ---------------------------------------------------------------------------
// Athlètes & invitations
// ---------------------------------------------------------------------------

export interface AdminAthlete {
  id: string;
  firstName: string;
  lastName: string;
  email: string | null;
  clubId: string;
  clubName: string;
  level: AthleteLevel | null;
  status: AthleteStatus;
  invitationPending: boolean;
  createdAt: string;
  inviteExpiresAt?: string | null;
  coachCount?: number;
  /** CLUB, SOLO (coach indépendant) ou PERSONAL (espace sans coach de l'athlète). */
  spaceKind?: 'CLUB' | 'SOLO' | 'PERSONAL';
  /** Autres fiches du même compte : une personne a une fiche par espace où elle a été suivie. */
  otherFiches?: number;
}

export interface InvitationAdmin {
  athleteId: string;
  firstName: string;
  lastName: string;
  clubName: string;
  expiresAt: string;
  email?: string | null;
  expired?: boolean;
  clubId?: string;
}

/** Lien régénéré : rendu au client car l'e-mail peut ne jamais arriver. */
export interface InvitationLink {
  url: string;
  expiresAt: string;
  emailSent: boolean;
}

// ---------------------------------------------------------------------------
// Configuration plateforme
// ---------------------------------------------------------------------------

export type PlatformSettingState = 'ON' | 'OFF' | 'PARTIAL';

export interface PlatformSetting {
  key: string;
  label: string;
  /** Porte la couleur de la pastille ; le sens est dans `stateLabel`. */
  state: PlatformSettingState;
  /**
   * Ce que cet état s'appelle. Distinct de `state` parce que « actif / inactif » ne convient pas
   * à tous les réglages : une inscription *libre* n'est pas une inscription *inactive*.
   */
  stateLabel?: string;
  detail: string;
  /** Variable d'environnement concernée — jamais sa valeur. */
  source: string;
}

export interface AdminPlatform {
  environment: string;
  version: string;
  timezone: string;
  frontendUrl: string;
  registrationMode: string;
  mailDailyQuota: number;
  mailMonthlyQuota: number;
  mailLogRetentionDays: number;
  settings: PlatformSetting[];
}

// ---------------------------------------------------------------------------
// Libellés (UI française, code anglais)
// ---------------------------------------------------------------------------

export const ROLE_LABELS: Record<UserRole, string> = {
  PLATFORM_ADMIN: 'Admin plateforme',
  HEAD_COACH: 'Responsable club',
  COACH: 'Coach',
  ATHLETE: 'Athlète',
};

export const USER_STATUS_LABELS: Record<UserStatus, string> = {
  ACTIVE: 'Actif',
  INVITED: 'Invité',
  SUSPENDED: 'Suspendu',
};

export const CLUB_STATUS_LABELS: Record<ClubStatus, string> = {
  ACTIVE: 'Actif',
  SUSPENDED: 'Suspendu',
};

export const ATHLETE_LEVEL_LABELS: Record<AthleteLevel, string> = {
  BEGINNER: 'Débutant',
  INTERMEDIATE: 'Intermédiaire',
  ADVANCED: 'Avancé',
  ELITE: 'Élite',
};

export const ATHLETE_STATUS_LABELS: Record<AthleteStatus, string> = {
  ACTIVE: 'Actif',
  PAUSED: 'En pause',
  ARCHIVED: 'Archivé',
};

/** Pastille de statut : même vocabulaire de couleurs que le reste du produit. */
export function userStatusBadge(status: UserStatus): string {
  return status === 'ACTIVE' ? 'badge-success' : status === 'INVITED' ? 'badge-info' : 'badge-danger';
}

export function clubStatusBadge(status: ClubStatus): string {
  return status === 'ACTIVE' ? 'badge-success' : 'badge-danger';
}

// ---------------------------------------------------------------------------
// Strava & e-mails (inchangés)
// ---------------------------------------------------------------------------

/** Abonnement Strava aux événements d'activité, tel que Strava le renvoie. */
export interface StravaSubscription {
  id: number;
  callbackUrl: string;
}

/**
 * État du webhook Strava sur cet environnement. `configured` dit si les deux réglages
 * (adresse de rappel, jeton de validation) sont posés — sans eux, l'abonnement ne peut pas
 * être créé et la synchronisation reste horaire.
 */
export interface StravaWebhookState {
  configured: boolean;
  callbackUrl: string;
  /**
   * Chemin réellement servi par l'API, préfixe de contexte compris (`/api/public/strava/webhook`).
   * Affiché parce que c'est l'oubli qui coûtait le plus cher : l'adresse recopiée sans `/api`
   * renvoie une 404, et Strava refuse l'abonnement sur un « callback url not verifiable » qui
   * ne dit pas ce qu'il a appelé.
   */
  expectedPath: string;
  /** Ce qui empêche l'adresse posée de fonctionner, ou `null` si elle est plausible. */
  callbackUrlProblem: string | null;
  subscriptions: StravaSubscription[];
}

/** Consommation d'e-mails : où en est-on du plafond, et qui le consomme. */
export interface MailStats {
  today: number;
  dailyQuota: number;
  month: number;
  monthlyQuota: number;
  failed7d: number;
  byDay: MailDay[];
  byKind: MailKindVolume[];
}

export interface MailDay {
  date: string;
  sent: number;
  failed: number;
}

export interface MailKindVolume {
  kind: string;
  label: string;
  /** Envoi sans autre canal de secours : c'est ce qu'on ne coupe jamais pour tenir un plafond. */
  transactional: boolean;
  count: number;
}

/** Une ligne du journal : sert à répondre à « untel a-t-il bien reçu son lien ? ». */
export interface MailLogEntry {
  recipient: string;
  subject: string;
  kind: string;
  label: string;
  audience: string | null;
  sent: boolean;
  errorMessage: string | null;
  sentAt: string;
}

// ---------------------------------------------------------------------------
// Hub de pilotage : montres, usage des écrans, journal d'erreurs
// ---------------------------------------------------------------------------

export interface AdminWatchConnection {
  provider: 'STRAVA' | 'GARMIN' | 'COROS' | string;
  connectedAt: string | null;
  lastImportAt: string | null;
  lastSyncAt: string | null;
}

export interface AdminPageUsage {
  days: number;
  since: string;
  totalSeconds: number;
  activeUsers: number;
  daily: { day: string; seconds: number; users: number }[];
  routes: AdminPageUsageRoute[];
  users: AdminPageUsageUser[];
}

export interface AdminPageUsageRoute {
  route: string;
  seconds: number;
  views: number;
  users: number;
  coachSeconds: number;
  athleteSeconds: number;
}

export interface AdminPageUsageUser {
  userId: string;
  fullName: string | null;
  email: string | null;
  role: UserRole | null;
  seconds: number;
  views: number;
  pages: number;
  topRoute: string;
  topRouteSeconds: number;
  lastDay: string | null;
}

export interface AdminUserPageRow {
  route: string;
  seconds: number;
  views: number;
  lastDay: string | null;
}

export type ErrorEventStatus = 'OPEN' | 'RESOLVED' | 'IGNORED';
export type ErrorEventSource = 'SERVER' | 'CLIENT';

export interface AdminErrorEvent {
  id: string;
  source: ErrorEventSource;
  status: ErrorEventStatus;
  title: string;
  logger: string | null;
  exceptionClass: string | null;
  lastMessage: string | null;
  stackTrace: string | null;
  lastPath: string | null;
  lastMethod: string | null;
  lastCorrelationId: string | null;
  lastAppVersion: string | null;
  lastUserAgent: string | null;
  lastUserId: string | null;
  occurrences: number;
  firstSeenAt: string;
  lastSeenAt: string;
  resolvedAt: string | null;
  reopened: boolean;
  note: string | null;
}

export interface AdminErrorSummary {
  open: number;
  openLast24h: number;
  resolved: number;
  ignored: number;
}

// --- Hub de pilotage : indicateurs produit ------------------------------------------------

export interface InsightPersonRef {
  userId: string;
  fullName: string | null;
  email: string;
}

export interface FunnelStep {
  key: string;
  label: string;
  hint: string;
  count: number;
  /** Coachs arrêtés juste avant cette étape (les plus récents). */
  stuck: InsightPersonRef[];
}

export interface ActivationFunnel {
  days: number;
  registered: number;
  steps: FunnelStep[];
}

export interface RetentionCohort {
  weekStart: string;
  size: number;
  /** Part active la semaine k après l'inscription (k = 1 en tête) ; null = pas encore passée. */
  retention: (number | null)[];
}

export interface RetentionCohorts {
  role: string;
  weeks: number;
  cohorts: RetentionCohort[];
}

export interface FeatureAdoption {
  key: string;
  label: string;
  hint: string;
  clubs: number;
  activeClubs: number;
}

export interface Adoption {
  days: number;
  activeClubs: number;
  features: FeatureAdoption[];
}

export type CoachRiskReason = 'INACTIVE' | 'NO_PLAN' | 'NO_ATHLETE';

export interface CoachAtRisk {
  userId: string;
  fullName: string | null;
  email: string;
  clubName: string | null;
  lastSeenAt: string | null;
  createdAt: string;
  activeAthletes: number;
  athletesPlannedNextWeek: number;
  reasons: CoachRiskReason[];
}

export interface UnplannedAthlete {
  athleteId: string;
  name: string;
  clubName: string | null;
  lastPlannedDate: string | null;
}

export interface CoachUnplanned {
  coachId: string;
  coachName: string | null;
  coachEmail: string;
  activeAthletes: number;
  athletes: UnplannedAthlete[];
}

export interface ClubFeedback {
  clubId: string;
  clubName: string;
  done: number;
  withFeedback: number;
}

export interface FeedbackRate {
  days: number;
  done: number;
  withFeedback: number;
  clubs: ClubFeedback[];
}

// --- Hub de pilotage : santé technique ----------------------------------------------------

export interface ProviderHealth {
  provider: string;
  configured: boolean;
  connections: number;
  syncedLast24h: number;
  inError: number;
  stale: number;
  lastActivityAt: string | null;
}

export interface ConnectionIssue {
  athleteId: string;
  athleteName: string;
  clubName: string | null;
  provider: string;
  connectedAt: string | null;
  lastSyncAt: string | null;
  lastErrorAt: string | null;
  lastError: string | null;
  /** ERROR (dernier essai en échec) ou STALE (pas de synchro depuis plus de 24 h). */
  kind: string;
}

export interface SyncHealth {
  providers: ProviderHealth[];
  issues: ConnectionIssue[];
}

export interface RouteTiming {
  method: string;
  route: string;
  calls: number;
  avgMs: number;
  maxMs: number;
  /** Borne haute de la tranche du 95e centile (100, 300, 1000, 3000 ms) ; null au-delà de 3 s. */
  p95Under: number | null;
  slowShare: number;
  serverErrors: number;
  previousAvgMs: number | null;
}

export interface ApiTimings {
  days: number;
  currentVersion: string | null;
  previousVersion: string | null;
  calls: number;
  routes: RouteTiming[];
}

export interface PilotageDigest {
  from: string;
  to: string;
  newCoaches: number;
  newAthletes: number;
  activeUsers: number;
  activeUsersPrevious: number | null;
  openErrors: number;
  errorsThisWeek: number;
  coachesAtRisk: number;
  athletesWithoutPlan: number;
  syncIssues: number;
  feedbackRate: number | null;
  doneSessions: number;
}

// --- Annonces -----------------------------------------------------------------------------

export type AnnouncementAudience = 'ALL' | 'COACHES' | 'ATHLETES';

export interface AdminAnnouncement {
  id: string;
  title: string;
  body: string | null;
  audience: AnnouncementAudience;
  linkUrl: string | null;
  linkLabel: string | null;
  startsAt: string;
  endsAt: string | null;
  active: boolean;
  live: boolean;
  createdAt: string;
  seen: number;
  clicked: number;
  dismissed: number;
  kind: AnnouncementKind;
  /** Réponses reçues (bandeau NPS). */
  answers: number;
  /** Score NPS de -100 à 100, `null` sans réponse. */
  nps: number | null;
}

export type AnnouncementKind = 'INFO' | 'NPS';

export interface NpsVerbatim {
  at: string;
  score: number;
  comment: string;
  role: 'COACH' | 'ATHLETE' | null;
  userId: string;
  name: string | null;
}

export interface NpsResult {
  announcementId: string;
  title: string;
  answers: number;
  seen: number;
  nps: number | null;
  promoters: number;
  passives: number;
  detractors: number;
  /** Nombre de réponses par note, de 0 à 10. */
  distribution: number[];
  byRole: { role: 'COACH' | 'ATHLETE'; answers: number; nps: number | null }[];
  verbatims: NpsVerbatim[];
}

export interface AnnouncementRequest {
  kind?: AnnouncementKind;
  title: string;
  body?: string | null;
  audience?: AnnouncementAudience;
  linkUrl?: string | null;
  linkLabel?: string | null;
  startsAt?: string | null;
  endsAt?: string | null;
  active?: boolean;
}

// ---------------------------------------------------------------------------
// Cockpit du tableau de bord
// ---------------------------------------------------------------------------

export interface CockpitPoint {
  weekStart: string;
  value: number | null;
  /** Semaine en cours, donc incomplète. */
  partial: boolean;
}

export type CockpitMetric =
  | 'coaches-active'
  | 'athletes-active'
  | 'sessions-done'
  | 'feedback-rate'
  | 'new-coaches'
  | 'paid-clubs';

export interface CockpitKpi {
  key: CockpitMetric;
  label: string;
  hint: string;
  value: number | null;
  previous: number | null;
  /** `count` : un nombre ; `percent` : une part entre 0 et 1. */
  unit: 'count' | 'percent';
  target: number | null;
  points: CockpitPoint[];
  detail: string | null;
  link: string | null;
}

export interface CockpitOfferCount {
  offer: ClubOffer;
  label: string;
  clubs: number;
}

export interface CockpitKpis {
  weeks: number;
  kpis: CockpitKpi[];
  offers: CockpitOfferCount[];
}

export interface CockpitTask {
  key: string;
  schedule: string;
  lastRunAt: string | null;
  lastStatus: 'NONE' | 'STARTED' | 'SUCCESS' | 'ERROR' | string;
  nextRunAt: string | null;
  runs: number;
  failures: number;
  lastDurationMs: number | null;
  maxDurationMs: number | null;
  lastFailureAt: string | null;
  lastError: string | null;
}

export interface CockpitTasks {
  since: string;
  tasks: CockpitTask[];
}

export interface CockpitHealth {
  version: string;
  startedAt: string;
  openErrors: number;
  openErrors24h: number;
  /** -1 quand l'état des synchros n'a pas pu être lu. */
  syncIssues: number;
  failingTasks: number;
  tasks: number;
}

export type CockpitFeedKind =
  | 'SIGNUP_COACH'
  | 'SIGNUP_ATHLETE'
  | 'CLUB'
  | 'ATHLETE'
  | 'WATCH'
  | 'FEEDBACK'
  | 'ERROR';

export interface CockpitFeedItem {
  at: string;
  kind: CockpitFeedKind;
  title: string;
  detail: string | null;
  link: string | null;
  refId: string | null;
}

// ---------------------------------------------------------------------------
// Relation client
// ---------------------------------------------------------------------------

/** Segment d'adresse : `users` pour un compte, `clubs` pour un club. */
export type RelationTarget = 'users' | 'clubs';

export interface RelationNote {
  id: string;
  kind: 'NOTE' | 'EMAIL';
  subject: string | null;
  body: string;
  authorName: string | null;
  createdAt: string;
}

export interface RelationReminder {
  id: string;
  targetType: 'USER' | 'CLUB';
  targetId: string;
  targetLabel: string | null;
  dueOn: string;
  body: string;
  doneAt: string | null;
  createdByName: string | null;
  overdue: boolean;
}

export interface RelationPanel {
  targetType: 'USER' | 'CLUB';
  targetId: string;
  tags: string[];
  notes: RelationNote[];
  reminders: RelationReminder[];
}

export interface RelationTagCount {
  tag: string;
  count: number;
}

export interface RelationTagged {
  targetType: 'USER' | 'CLUB';
  targetId: string;
  label: string;
  detail: string | null;
  tags: string[];
}

export interface RelationTemplate {
  key: string;
  label: string;
  subject: string;
  body: string;
}

export type TimelineKind =
  | 'SIGNUP'
  | 'SEEN'
  | 'MILESTONE'
  | 'WATCH'
  | 'MAIL'
  | 'AUDIT'
  | 'NOTE'
  | 'ADMIN_MAIL'
  | 'FEEDBACK';

export interface TimelineItem {
  at: string;
  kind: TimelineKind;
  title: string;
  detail: string | null;
}

export interface ClubHealthPart {
  key: string;
  label: string;
  points: number;
  max: number;
  detail: string;
}

export interface ClubHealth {
  clubId: string;
  name: string;
  offer: string;
  score: number;
  level: 'GOOD' | 'WATCH' | 'RISK' | 'EMPTY';
  levelLabel: string;
  activeAthletes: number;
  coachLastSeenAt: string | null;
  parts: ClubHealthPart[];
  tags: string[];
}

// ---------------------------------------------------------------------------
// Croissance (lot C)
// ---------------------------------------------------------------------------

export interface GrowthMetricHistory {
  key: string;
  label: string;
  unit: 'count' | 'percent';
  values: (number | null)[];
}

export interface GrowthHistory {
  weeks: string[];
  metrics: GrowthMetricHistory[];
}

export interface SignupSourceCount {
  source: string | null;
  label: string;
  coaches: number;
  athletes: number;
}

export interface SignupSources {
  days: number;
  coaches: number;
  athletes: number;
  sources: SignupSourceCount[];
  trialsStarted: number;
  trialSignups: number;
  trialConversion: number | null;
  countingSince: string | null;
}

export type NudgeKind = 'NO_ATHLETE' | 'NO_WORKOUT';

export interface AutoNudges {
  enabled: boolean;
  sentNoAthlete: number;
  sentNoWorkout: number;
  recent: { userId: string; name: string | null; kind: NudgeKind; at: string }[];
  pending: { userId: string; name: string; kind: NudgeKind; signedUpAt: string }[];
}

export interface AppVersions {
  days: number;
  currentVersion: string;
  deployedAt: string | null;
  users: number;
  upToDate: number;
  versions: { version: string; users: number; current: boolean }[];
  platforms: { os: string; mode: 'standalone' | 'browser' | null; label: string; users: number }[];
  outdated: {
    id: string;
    name: string;
    email: string;
    role: string;
    version: string;
    os: string | null;
    mode: 'standalone' | 'browser' | null;
    lastSeenAt: string | null;
    stuck: boolean;
  }[];
}

// ---------------------------------------------------------------------------------------------
// Messagerie de l'administration
// ---------------------------------------------------------------------------------------------

export type InboxFilter = 'inbox' | 'unread' | 'accounts' | 'requests' | 'others' | 'archived';
export type InboxContactKind = 'COACH' | 'ATHLETE' | 'ADMIN' | 'REQUEST' | 'CONTACT';

export interface InboxStatus {
  sendEnabled: boolean;
  from: string | null;
  inboundEnabled: boolean;
  replyAddress: string | null;
  fallbackReplyTo: string | null;
}

export interface InboxContact {
  kind: InboxContactKind;
  name: string | null;
  email: string;
  label: string;
  userId: string | null;
  clubRequestId: string | null;
}

export interface InboxSummary {
  id: string;
  contact: InboxContact;
  subject: string | null;
  preview: string | null;
  lastDirection: 'IN' | 'OUT' | null;
  lastMessageAt: string;
  unread: number;
  status: 'OPEN' | 'ARCHIVED';
}

export interface InboxMessage {
  id: string;
  direction: 'IN' | 'OUT';
  at: string;
  subject: string | null;
  body: string;
  quoted: string | null;
  otherSender: string | null;
  attachments: string[];
  authorName: string | null;
  deliveryError: string | null;
}

export interface InboxDetail {
  id: string;
  contact: InboxContact;
  subject: string | null;
  status: 'OPEN' | 'ARCHIVED';
  unread: number;
  messages: InboxMessage[];
}

export interface InboxContactOption {
  kind: 'USER' | 'REQUEST';
  id: string;
  name: string | null;
  email: string;
  label: string;
}

export interface InboxStartRequest {
  userId?: string | null;
  clubRequestId?: string | null;
  email?: string | null;
  name?: string | null;
  subject: string;
  body: string;
}
