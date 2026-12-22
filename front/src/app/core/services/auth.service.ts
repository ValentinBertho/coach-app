import { FormTrap } from '../../shared/forms/form-trap';
import { HttpClient } from '@angular/common/http';
import { Injectable, Injector, computed, inject, signal } from '@angular/core';
import { Observable, finalize, shareReplay, tap, throwError } from 'rxjs';
import { environment } from '../../../environments/environment';
import { clearFeedbackQueue } from './feedback-queue.storage';
import { markTrialStarted } from '../signup-source';
import {
  AuthResponse,
  ClubCreationRequestSubmission,
  LoginRequest,
  PaceUnit,
  RegisterRequest,
  RegistrationModeInfo,
  User,
} from '../models/user.model';

const ACCESS_KEY = 'darilab.accessToken';
/**
 * Ancien emplacement du jeton de rafraîchissement. Il vit désormais dans un cookie `HttpOnly`
 * posé par le serveur, hors de portée de tout script ; la clé n'est plus lue, seulement effacée
 * là où une ancienne version l'aurait laissée.
 */
const LEGACY_REFRESH_KEY = 'darilab.refreshToken';
const USER_KEY = 'darilab.user';

/**
 * Session de l'administrateur mise de côté pendant une impersonation. Trois clés distinctes, et
 * non un drapeau : la session empruntée écrit par-dessus les clés normales, il faut donc que la
 * sienne survive ailleurs — sinon « revenir à mon compte » n'aurait rien à restaurer.
 */
/** Espace de travail actif d'un coach multi-club, mémorisé par navigateur. */
const ACTIVE_CLUB_KEY = 'darilab.activeClubId';

const IMP_ACCESS_KEY = 'darilab.impersonator.accessToken';
const LEGACY_IMP_REFRESH_KEY = 'darilab.impersonator.refreshToken';
const IMP_USER_KEY = 'darilab.impersonator.user';

/** L'espace actif mémorisé, ou null. Un stockage refusé n'est pas une erreur. */
function readStoredActiveClub(): string | null {
  try {
    return localStorage.getItem(ACTIVE_CLUB_KEY);
  } catch {
    return null;
  }
}

function readStoredUser(key: string = USER_KEY): User | null {
  const raw = localStorage.getItem(key);
  if (!raw) return null;
  try {
    return JSON.parse(raw) as User;
  } catch {
    // Valeur corrompue : sans ce filet, l'exception remontait à l'instanciation d'un service
    // `providedIn: 'root'` — écran blanc au démarrage, et aucun moyen de s'en sortir côté
    // utilisateur puisque l'application ne se chargeait plus assez pour offrir « se déconnecter ».
    localStorage.removeItem(key);
    return null;
  }
}

/** Domaine des adresses des espaces d'essai (cf. TrialService côté serveur). */
export const TRIAL_EMAIL_SUFFIX = '.essai.invalid';

export function isTrialEmail(email: string | null | undefined): boolean {
  return !!email && email.toLowerCase().endsWith(TRIAL_EMAIL_SUFFIX);
}

/**
 * État d'authentification (stateless côté front : JWT en localStorage).
 * Expose des signals `token` / `currentUser` consommés par les guards et l'UI.
 */
@Injectable({ providedIn: 'root' })
export class AuthService {
  private readonly http = inject(HttpClient);
  private readonly base = `${environment.apiUrl}/auth`;
  /**
   * Résolution tardive de `PushService` : il dépend de `SwPush`, qui n'existe que si
   * `provideServiceWorker` est en place. L'injecter au constructeur ferait de l'authentification
   * — le service le plus bas de la pile — un dépendant du service worker, et casserait tout
   * contexte de test qui ne le fournit pas. On le demande au moment du logout, ou pas du tout.
   */
  private readonly injector = inject(Injector);

  readonly token = signal<string | null>(localStorage.getItem(ACCESS_KEY));
  readonly currentUser = signal<User | null>(readStoredUser());

  /**
   * L'espace explicitement choisi, ou {@code null} tant qu'aucun choix n'a été fait.
   *
   * <p>Mémorisé par navigateur : un coach qui travaille dans deux clubs ne veut pas rechoisir à
   * chaque ouverture. Effacé à la déconnexion, comme le reste de la session.</p>
   */
  readonly activeClubId = signal<string | null>(readStoredActiveClub());
  readonly isAuthenticated = computed(() => this.token() !== null);

  /**
   * Compte de l'administrateur pendant une impersonation, `null` en session normale. Alimente le
   * bandeau permanent : une session empruntée qui ne se voit pas est un piège — on finit par
   * écrire dans le compte de quelqu'un d'autre en croyant être chez soi.
   */
  readonly impersonator = signal<User | null>(readStoredUser(IMP_USER_KEY));
  readonly isImpersonating = computed(() => this.impersonator() !== null);

  /** Refresh en cours partagé : évite les rafraîchissements concurrents sur une salve de 401. */
  private refreshInFlight: Observable<AuthResponse> | null = null;

  /**
   * Une session peut-elle se prolonger ? Oui dès qu'on est connecté, sauf en impersonation : la
   * session empruntée n'a pas de jeton de rafraîchissement, et le cookie présent est celui de
   * l'administrateur — le présenter rendrait sa propre session à la place de celle qu'il regarde.
   */
  canRefresh(): boolean {
    return this.token() !== null && !this.isImpersonating();
  }

  /**
   * Rafraîchit silencieusement l'access token (rotation côté serveur). Le jeton de
   * rafraîchissement voyage dans un cookie `HttpOnly` : le navigateur le joint seul, ce code ne
   * le voit jamais. Partagé entre appelants concurrents — deux rotations simultanées du même
   * jeton seraient prises pour un rejeu, et le serveur fermerait la session.
   */
  refresh(): Observable<AuthResponse> {
    if (this.refreshInFlight) {
      return this.refreshInFlight;
    }
    if (this.isImpersonating()) {
      return throwError(() => new Error('Une impersonation ne se prolonge pas.'));
    }
    this.refreshInFlight = this.http
      .post<AuthResponse>(`${this.base}/refresh`, {}, { withCredentials: true })
      .pipe(
        tap((res) => this.applySession(res)),
        shareReplay(1),
        finalize(() => { this.refreshInFlight = null; }),
      );
    return this.refreshInFlight;
  }

  /**
   * Rafraîchit le jeton d'avance s'il est sur le point d'expirer. Appelé au démarrage et chaque
   * fois que l'application revient au premier plan.
   *
   * <p>Jusqu'ici le rafraîchissement était purement réactif : on attendait un 401. Sur mobile,
   * l'application est ouverte quelques minutes puis mise en arrière-plan des heures ; au retour,
   * <b>toutes</b> les requêtes du premier écran partaient avec un jeton périmé, échouaient
   * ensemble, et la session se rejouait sur un rafraîchissement au milieu d'une salve d'erreurs.
   * Une requête d'avance, au moment où rien d'autre ne se passe, remplace tout cela.</p>
   *
   * <p>Best-effort et silencieux : un échec ici ne dit rien de plus que « on réessaiera au
   * prochain appel », et l'intercepteur reste le filet de sécurité.</p>
   */
  ensureFreshToken(): void {
    if (!this.canRefresh()) {
      return;
    }
    const expiry = this.accessTokenExpiry();
    // Marge d'une minute : au-delà, on laisse vivre le jeton — le rafraîchir à chaque retour au
    // premier plan ferait tourner la rotation des jetons pour rien.
    if (expiry != null && expiry - Date.now() > 60_000) {
      return;
    }
    this.refresh().subscribe({ next: () => undefined, error: () => undefined });
  }

  /** Instant d'expiration (ms) de l'access token, lu dans le JWT ; `null` s'il est illisible. */
  private accessTokenExpiry(): number | null {
    const token = this.token();
    const payload = token?.split('.')[1];
    if (!payload) return null;
    try {
      const json = atob(payload.replace(/-/g, '+').replace(/_/g, '/'));
      const exp = (JSON.parse(json) as { exp?: number }).exp;
      return typeof exp === 'number' ? exp * 1000 : null;
    } catch {
      // Jeton opaque ou tronqué : on ne sait pas, donc on rafraîchit (le cas se traite tout seul).
      return null;
    }
  }

  /** Identifiant du club courant (scoping tenant des appels API). */
  /**
   * L'espace de travail <b>actif</b> du coach.
   *
   * <p>Une quarantaine d'appels lisent cette méthode pour composer leurs adresses `/clubs/{id}/…`.
   * Le sélecteur multi-espace se branche donc ici, et nulle part ailleurs : changer d'espace change
   * ce que cette méthode rend, et toute l'application suit sans qu'un seul appelant bouge.
   * L'alternative — passer l'espace actif en paramètre partout — aurait demandé de toucher ces
   * quarante endroits, et d'en oublier.</p>
   *
   * <p>Repli sur le club principal : c'est le comportement d'avant, et celui de l'immense majorité
   * des coachs, qui n'ont qu'un espace.</p>
   */
  clubId(): string | null {
    return this.activeClubId() ?? this.currentUser()?.clubId ?? null;
  }

  /**
   * Change d'espace de travail.
   *
   * <p>Aucune vérification côté client : c'est le serveur qui décide de ce à quoi ce coach a accès,
   * et il refuse déjà tout club dont il n'est pas membre. Choisir un espace interdit ne donnerait
   * qu'une suite de 403 — pas un accès.</p>
   */
  setActiveClub(clubId: string | null): void {
    this.activeClubId.set(clubId);
    try {
      if (clubId) {
        localStorage.setItem(ACTIVE_CLUB_KEY, clubId);
      } else {
        localStorage.removeItem(ACTIVE_CLUB_KEY);
      }
    } catch {
      // Navigation privée, stockage refusé : l'espace reste actif pour la session, il n'est
      // simplement pas mémorisé. Ce n'est pas une raison d'échouer.
    }
  }

  /**
   * L'espace courant est-il celui d'un coach indépendant ?
   *
   * <p>Décide du vocabulaire, jamais des droits. Absent de la réponse d'un serveur antérieur, il
   * vaut faux : on retombe sur le vocabulaire « club », qui est le comportement d'avant.</p>
   */
  soloPractice(): boolean {
    return this.currentUser()?.soloPractice === true;
  }

  /**
   * Écran d'accueil du rôle courant — **source unique** de cette correspondance.
   *
   * <p>Elle était recopiée dans la page de connexion et la 404, et absente partout ailleurs :
   * la landing, les gardes et la PWA renvoyaient tout le monde vers `/app`. Un athlète y
   * atterrissait donc dans le cockpit coach, qui se peuplait de « Accès refusé » puisque le
   * serveur refuse — à raison — toute la surface club à son jeton.</p>
   */
  homeRoute(): string {
    switch (this.currentUser()?.role) {
      case 'PLATFORM_ADMIN': return '/admin';
      // Avec ou sans coach, l'athlète a désormais une fiche (son espace personnel s'il n'est pas
      // suivi) : il arrive sur sa journée — séance du jour en tête. Le calendrier était l'écran
      // d'ouverture des athlètes suivis, ce qui obligeait à un geste de plus pour savoir quoi
      // courir aujourd'hui. Sans fiche — un client resté sur une ancienne
      // version du serveur —, on l'envoie chercher un coach comme avant.
      case 'ATHLETE': return this.currentUser()?.athleteId
        ? '/athlete/today'
        : '/coachs';
      case 'COACH':
      // « Ma journée » d'abord : c'est là que se trouve ce qui attend le coach ce matin.
      case 'HEAD_COACH': return '/app/journee';
      default: return '/login';
    }
  }

  /**
   * L'athlète est-il suivi par un coach ? Il a une fiche, et ce n'est pas celle de son espace
   * personnel.
   */
  hasCoach(): boolean {
    const u = this.currentUser();
    return !!u?.athleteId && !u.personalSpace;
  }

  /** Le rôle courant a-t-il accès au cockpit coach (`/app`) ? */
  isCoach(): boolean {
    const role = this.currentUser()?.role;
    return role === 'COACH' || role === 'HEAD_COACH' || role === 'PLATFORM_ADMIN';
  }

  /**
   * Compte d'un espace d'essai (« Essayer sans inscription ») : il se reconnaît à son adresse,
   * fictive et propre à l'essai. Alimente le bandeau d'essai et masque ce qui n'y a pas de sens.
   */
  readonly isTrial = computed(() => isTrialEmail(this.currentUser()?.email));

  /** L'essai sans inscription est-il ouvert sur cette instance ? */
  trialStatus(): Observable<{ enabled: boolean }> {
    return this.http.get<{ enabled: boolean }>(`${environment.apiUrl}/public/trial`);
  }

  /**
   * Ouvre un espace d'essai jetable, rempli comme la démonstration, et y connecte le visiteur en
   * tant que coach. Supprimé avec tout son contenu au bout de 24 heures.
   */
  startTrial(): Observable<AuthResponse> {
    return this.http
      .post<AuthResponse>(`${environment.apiUrl}/public/trial`, {})
      .pipe(tap((res) => {
        // Une inscription qui suivrait dans ce navigateur viendra de cet essai.
        markTrialStarted();
        this.applySession(res);
      }));
  }

  /** Dans un essai : passe du côté coach au côté athlète, ou l'inverse. */
  switchTrialSide(): Observable<AuthResponse> {
    return this.http
      .post<AuthResponse>(`${environment.apiUrl}/trial/switch`, {})
      .pipe(tap((res) => {
        // Le club actif mémorisé appartient à la session d'avant.
        this.setActiveClub(null);
        this.applySession(res);
      }));
  }

  register(request: RegisterRequest, trap?: FormTrap): Observable<AuthResponse> {
    return this.http
      .post<AuthResponse>(`${this.base}/register`, request, { headers: trap?.headers() })
      .pipe(tap((res) => this.applySession(res)));
  }

  /**
   * Le régime d'inscription de l'instance, lu avant d'afficher le formulaire.
   *
   * <p>Sans lui, la page d'inscription montrait toujours le formulaire complet : le candidat
   * choisissait un mot de passe, cochait les conditions, et découvrait le régime réel au moment
   * du refus — pour un compte qui n'allait pas exister.</p>
   */
  registrationMode(): Observable<RegistrationModeInfo> {
    return this.http.get<RegistrationModeInfo>(`${environment.apiUrl}/public/registration-mode`);
  }

  /**
   * Dépôt d'une demande de création de club. N'ouvre aucune session : rien n'est créé tant qu'un
   * administrateur n'a pas validé.
   */
  submitClubRequest(request: ClubCreationRequestSubmission, trap?: FormTrap): Observable<void> {
    return this.http.post<void>(`${environment.apiUrl}/public/club-requests`, request,
      { headers: trap?.headers() });
  }

  /**
   * Connexion par mot de passe. Pour un administrateur, la réponse ne porte qu'un défi (`mfa`) :
   * aucune session n'est ouverte avant `verifyMfa`.
   */
  login(request: LoginRequest): Observable<AuthResponse> {
    return this.http
      .post<AuthResponse>(`${this.base}/login`, request)
      .pipe(tap((res) => this.applySession(res)));
  }

  /** Second facteur : code à six chiffres de l'application, ou code de secours. */
  verifyMfa(challengeToken: string, code: string): Observable<AuthResponse> {
    return this.http
      .post<AuthResponse>(`${this.base}/mfa/verify`, { challengeToken, code }, { withCredentials: true })
      .pipe(tap((res) => this.applySession(res)));
  }

  /**
   * Onboarding athlète par lien magique : définit identifiants + session.
   *
   * `termsAccepted` est désormais transmis et exigé par le serveur : les athlètes — moitié des
   * utilisateurs, et les personnes concernées par les données de santé — n'acceptaient jamais
   * les CGU, donc ni l'avertissement santé ni la clause de bêta ne leur étaient opposables.
   */
  acceptInvitation(
    token: string,
    healthDataConsent: boolean,
    termsAccepted: boolean,
    email: string,
    password: string,
  ): Observable<AuthResponse> {
    return this.http
      .post<AuthResponse>(`${environment.apiUrl}/public/invitations/${token}/accept`, {
        healthDataConsent,
        termsAccepted,
        email,
        password,
      })
      .pipe(tap((res) => this.applySession(res)));
  }

  /** Demande de réinitialisation de mot de passe (réponse identique quel que soit le compte). */
  forgotPassword(email: string, trap?: FormTrap): Observable<{ ok: boolean }> {
    return this.http.post<{ ok: boolean }>(`${environment.apiUrl}/public/password-reset`, { email },
      { headers: trap?.headers() });
  }

  /** Valide un lien de réinitialisation. */
  checkReset(token: string): Observable<{ valid: boolean }> {
    return this.http.get<{ valid: boolean }>(`${environment.apiUrl}/public/password-reset/${token}`);
  }

  /** Applique le nouveau mot de passe et ouvre une session. */
  resetPassword(token: string, password: string): Observable<AuthResponse> {
    return this.http
      .post<AuthResponse>(`${environment.apiUrl}/public/password-reset/${token}`, { password })
      .pipe(tap((res) => this.applySession(res)));
  }

  /** Confirme l'adresse e-mail à partir du jeton reçu par e-mail. */
  /** `requestSentTo` : le coach à qui vient de partir la demande préparée à l'inscription. */
  verifyEmail(token: string): Observable<{ verified: boolean; requestSentTo?: string; invitedBy?: string }> {
    return this.http.post<{ verified: boolean; requestSentTo?: string; invitedBy?: string }>(`${environment.apiUrl}/public/verify-email/${token}`, {});
  }

  /** Renvoie l'e-mail de vérification au compte courant. */
  /** Édite le profil courant (nom, e-mail, préférence d'unité d'allure). */
  updateProfile(body: { fullName: string; email: string; paceUnit?: PaceUnit }): Observable<User> {
    return this.http.patch<User>(`${environment.apiUrl}/auth/me`, body).pipe(
      tap((user) => this.currentUser.set(user)),
    );
  }

  /** Changement de mot de passe (l'actuel est exigé côté serveur). */
  changePassword(currentPassword: string, newPassword: string): Observable<void> {
    return this.http.post<void>(`${environment.apiUrl}/auth/change-password`, { currentPassword, newPassword });
  }

  /** Unité d'allure préférée, avec repli sur min/km si le profil n'est pas encore chargé. */
  paceUnit(): PaceUnit {
    return this.currentUser()?.paceUnit ?? 'PACE';
  }

  resendVerification(): Observable<void> {
    return this.http.post<void>(`${this.base}/resend-verification`, {});
  }

  /** Met à jour localement le drapeau de vérification (après confirmation). */
  markEmailVerified(): void {
    const u = this.currentUser();
    if (u) {
      const next = { ...u, emailVerified: true };
      localStorage.setItem(USER_KEY, JSON.stringify(next));
      this.currentUser.set(next);
    }
  }

  /** Onboarding coach par lien magique : définit le mot de passe et ouvre la session. */
  acceptCoachInvitation(token: string, password: string, fullName?: string,
                        termsAccepted?: boolean): Observable<AuthResponse> {
    return this.http
      .post<AuthResponse>(`${environment.apiUrl}/public/coach-invitations/${token}/accept`,
        { password, fullName, termsAccepted })
      .pipe(tap((res) => this.applySession(res)));
  }

  /** Recharge le profil courant depuis le token (au démarrage de l'app). */
  loadCurrentUser(): Observable<User> {
    return this.http.get<User>(`${this.base}/me`).pipe(
      tap((user) => {
        localStorage.setItem(USER_KEY, JSON.stringify(user));
        this.currentUser.set(user);
      })
    );
  }

  /**
   * Déconnexion <b>voulue</b> par l'utilisateur : révoque la session côté serveur, coupe les
   * notifications de cet appareil, puis purge tout localement.
   *
   * <p>La révocation serveur vaut pour <b>tous</b> les appareils du compte — c'est le
   * comportement attendu quand on clique « Se déconnecter », et c'est exactement ce qu'il ne
   * faut pas faire tout seul dans le dos de l'utilisateur : voir {@link expireSession}.</p>
   */
  logout(): void {
    // Révocation côté serveur (best-effort) avant purge locale. L'ordre compte : ces appels
    // doivent partir tant que le jeton est encore lisible par l'intercepteur.
    // Toujours appelé, même sans jeton d'accès valide : c'est ce qui ferme la session portée par
    // le cookie et l'efface du navigateur.
    this.http.post(`${this.base}/logout`, {}, { withCredentials: true })
      .subscribe({ next: () => {}, error: () => {} });
    if (this.token()) {
      // Notifications push : l'abonnement du navigateur restait rattaché au compte précédent,
      // donc un appareil partagé continuait d'afficher ses notifications.
      void this.disablePush();
    }
    this.clearLocalSession();
  }

  /**
   * Fin de session <b>subie</b> : le serveur ne reconnaît plus nos jetons. On oublie la session
   * ici, et on ne touche à rien d'autre.
   *
   * <p>C'est la différence qui coûtait sa session aux athlètes. L'expiration automatique appelait
   * {@link logout}, donc {@code POST /auth/logout}, qui <b>invalide tous les jetons du compte,
   * sur tous les appareils</b>. Un incident sur le téléphone — le cas courant en mobilité —
   * déconnectait donc aussi l'ordinateur, et réciproquement. Pire : le jeton qu'on vient de
   * juger invalide sert quand même à révoquer les autres, qui, eux, étaient parfaitement bons.</p>
   *
   * <p>On ne coupe pas non plus les notifications : l'utilisateur n'a pas quitté cet appareil,
   * il va s'y reconnecter. Le désabonnement est réservé au départ volontaire.</p>
   */
  expireSession(): boolean {
    // Une impersonation n'a pas de jeton de rafraîchissement : son expiration est le cas normal,
    // pas un incident. Déconnecter l'administrateur pour autant lui ferait perdre sa propre
    // session parce qu'il a regardé un compte pendant un quart d'heure.
    if (this.isImpersonating() && this.stopImpersonation()) {
      return true;
    }
    this.clearLocalSession();
    return false;
  }

  private clearLocalSession(): void {
    this.forgetImpersonation();
    localStorage.removeItem(ACCESS_KEY);
    localStorage.removeItem(LEGACY_REFRESH_KEY);
    localStorage.removeItem(USER_KEY);
    // File des retours saisis hors ligne : elle contient des RPE, douleurs et fatigues (données
    // de santé, art. 9). Conservée au logout, elle était rejouée par le compte suivant sur le
    // même appareil — les retours de l'athlète A partaient sous le jeton de B.
    clearFeedbackQueue();
    this.token.set(null);
    this.currentUser.set(null);
    this.setActiveClub(null);
    void this.purgeCaches();
  }

  /**
   * Désabonne l'appareil des notifications push, si le service worker est disponible.
   * Chargé à la demande (cf. `injector`) et strictement best-effort : dans un contexte sans
   * service worker — tests, navigateur incompatible — il n'y a simplement rien à couper.
   */
  private async disablePush(): Promise<void> {
    try {
      const { PushService } = await import('./push.service');
      await this.injector.get(PushService).disable();
    } catch {
      // Service worker absent ou module indisponible : rien à désabonner.
    }
  }

  /**
   * Vide les caches du service worker à la déconnexion. Sans ça, sur un appareil partagé, le
   * compte suivant peut être servi depuis les réponses API du précédent (données de santé,
   * art. 9 RGPD). Best-effort : l'API Cache Storage n'existe pas partout (Safari privé, tests).
   */
  private async purgeCaches(): Promise<void> {
    if (typeof caches === 'undefined') {
      return;
    }
    try {
      const keys = await caches.keys();
      await Promise.all(keys.map((key) => caches.delete(key)));
    } catch {
      // Purge best-effort : un échec ne doit pas bloquer la déconnexion.
    }
  }

  /**
   * Prend la place d'un utilisateur : la session courante est mise de côté, la sienne s'installe.
   *
   * <p>Rien n'est révoqué côté serveur — l'administrateur reste connecté, il regarde simplement
   * l'application par les yeux de quelqu'un d'autre. La file des retours hors ligne est vidée au
   * passage : elle contient des ressentis (données de santé) saisis par un autre compte, et les
   * rejouer sous le jeton emprunté les attribuerait à la mauvaise personne.</p>
   */
  startImpersonation(res: { accessToken: string; user: User }): void {
    const own = this.currentUser();
    const ownAccess = localStorage.getItem(ACCESS_KEY);
    // Deux impersonations d'affilée ne doivent pas écraser la session d'origine par la précédente.
    // Le cookie de rafraîchissement de l'administrateur, lui, reste en place : rien à mettre de côté.
    if (own && ownAccess && !this.isImpersonating()) {
      localStorage.setItem(IMP_ACCESS_KEY, ownAccess);
      localStorage.setItem(IMP_USER_KEY, JSON.stringify(own));
      this.impersonator.set(own);
    }

    clearFeedbackQueue();
    localStorage.setItem(ACCESS_KEY, res.accessToken);
    // Pas de jeton de rafraîchissement pour une impersonation : elle expire, elle ne se prolonge pas.
    localStorage.setItem(USER_KEY, JSON.stringify(res.user));
    this.token.set(res.accessToken);
    this.currentUser.set(res.user);
  }

  /**
   * Rend la main : la session de l'administrateur reprend sa place.
   *
   * @returns `false` s'il n'y avait rien à restaurer — l'appelant traite alors la fin de session
   *          comme d'habitude plutôt que de laisser l'écran dans un état indéterminé.
   */
  stopImpersonation(): boolean {
    const access = localStorage.getItem(IMP_ACCESS_KEY);
    const user = readStoredUser(IMP_USER_KEY);
    if (!access || !user) {
      this.forgetImpersonation();
      return false;
    }
    clearFeedbackQueue();
    localStorage.setItem(ACCESS_KEY, access);
    localStorage.setItem(USER_KEY, JSON.stringify(user));
    this.token.set(access);
    this.currentUser.set(user);
    this.forgetImpersonation();
    return true;
  }

  private forgetImpersonation(): void {
    localStorage.removeItem(IMP_ACCESS_KEY);
    localStorage.removeItem(LEGACY_IMP_REFRESH_KEY);
    localStorage.removeItem(IMP_USER_KEY);
    this.impersonator.set(null);
  }

  private applySession(res: AuthResponse): void {
    if (!res.accessToken) {
      // Défi de double authentification : rien à enregistrer, la session n'existe pas encore.
      return;
    }
    localStorage.setItem(ACCESS_KEY, res.accessToken);
    // Le jeton de rafraîchissement est arrivé dans un cookie HttpOnly ; on efface la copie
    // qu'une version précédente aurait laissée dans le stockage, lisible par tout script.
    localStorage.removeItem(LEGACY_REFRESH_KEY);
    localStorage.setItem(USER_KEY, JSON.stringify(res.user));
    this.token.set(res.accessToken);
    this.currentUser.set(res.user);
  }
}
