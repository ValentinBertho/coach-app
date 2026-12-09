package com.coachrun.service;

import com.coachrun.dto.request.LoginRequest;
import com.coachrun.dto.request.ChangePasswordRequest;
import com.coachrun.dto.request.UpdateProfileRequest;
import com.coachrun.dto.request.RegisterRequest;
import com.coachrun.dto.response.AuthResponse;
import com.coachrun.dto.response.UserResponse;
import com.coachrun.entity.Athlete;
import com.coachrun.entity.User;
import com.coachrun.entity.enums.AdminAuditAction;
import com.coachrun.entity.enums.AdminAuditTarget;
import com.coachrun.entity.enums.AthleteStatus;
import com.coachrun.entity.enums.RegistrationMode;
import com.coachrun.entity.enums.UserRole;
import com.coachrun.entity.enums.UserStatus;
import com.coachrun.exception.ConflictException;
import com.coachrun.exception.NotFoundException;
import com.coachrun.exception.UnauthorizedException;
import com.coachrun.repository.AthleteRepository;
import com.coachrun.repository.UserRepository;
import com.coachrun.security.JwtService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * Authentification : inscription d'un coach (compte HEAD_COACH + club implicite),
 * connexion et rafraîchissement de jeton. Stateless (JWT).
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AuthService {

    private final UserRepository userRepository;
    private final AthleteRepository athleteRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final com.coachrun.security.LoginAttemptTracker loginAttempts;
    private final com.coachrun.security.RefreshTokenService refreshTokens;
    private final com.coachrun.security.MfaService mfa;
    private final NotificationService notificationService;
    private final PushNotificationService pushNotificationService;
    private final ClubProvisioningService clubProvisioningService;
    /**
     * Journal des accès. Les événements d'authentification s'écrivent en transaction séparée
     * ({@code recordDetached}) : un échec de connexion se termine par une exception, donc par un
     * rollback qui emporterait la trace — or c'est exactement la ligne qu'on vient chercher.
     */
    private final AdminAuditService audit;

    private static final java.security.SecureRandom RESET_RANDOM = new java.security.SecureRandom();

    @org.springframework.beans.factory.annotation.Value("${app.frontend-url}")
    private String frontendUrl;

    /** Mode d'inscription : « invite » (cohorte fermée) ou « open ». Prod : invite par défaut. */
    @org.springframework.beans.factory.annotation.Value("${app.registration.mode:open}")
    private String registrationMode;

    /** Code partagé de la cohorte, exigé en mode « invite ». */
    @org.springframework.beans.factory.annotation.Value("${app.registration.invite-code:}")
    private String registrationInviteCode;

    /**
     * Inscription directe, quand le régime de la plateforme l'autorise.
     *
     * <p>Trois régimes existent (cf. {@link RegistrationMode}) et cette méthode n'en sert que
     * deux. En mode {@code request}, l'inscription directe n'existe plus : le candidat dépose une
     * demande que l'administrateur arbitre, et c'est la validation qui ouvre le club. La route
     * reste servie pour rendre ce refus explicite — un 404 laisserait croire à une panne, et le
     * front, lui, montre directement le bon formulaire.</p>
     */
    @Transactional
    public AuthResponse register(RegisterRequest request) {
        requireDirectRegistrationAllowed();
        requireValidInvitation(request.invitationCode());
        if (userRepository.existsByEmailIgnoreCase(request.email())) {
            throw new ConflictException("Un compte existe déjà avec cet email.");
        }

        User user = clubProvisioningService.openClub(
                request.clubName(), request.fullName(), request.email(),
                passwordEncoder.encode(request.password()),
                // E-mail à vérifier : on n'enferme pas le coach hors de son espace, mais on
                // l'invite à confirmer.
                false,
                request.soloPractice());
        SignupSource source = SignupSource.fromCurrentRequest();
        user.setSignupSource(source.source());
        user.setSignupDetail(source.detail());
        user.setVerifyToken(randomToken());
        user.setVerifyExpiresAt(java.time.Instant.now().plus(7, java.time.temporal.ChronoUnit.DAYS));

        notificationService.notifyEmailVerification(user.getEmail(), user.getFullName(),
                frontendUrl + "/verify-email/" + user.getVerifyToken());
        log.info("Nouveau coach inscrit (espace={}, indépendant={}, e-mail à vérifier)",
                user.getClub() != null ? user.getClub().getId() : null, request.soloPractice());
        audit.recordDetached(AdminAuditService.Actor.of(user),
                AdminAuditAction.ACCOUNT_REGISTERED, AdminAuditTarget.USER,
                user.getId(), user.getEmail(),
                "Inscription directe" + (user.getClub() != null
                        ? ", club « " + user.getClub().getName() + " »" : ""));
        return toAuthResponse(user);
    }

    /**
     * Confirme l'adresse e-mail à partir du jeton de vérification (lien d'inscription).
     *
     * @return l'identifiant du compte confirmé, pour ce qui doit suivre la vérification
     */
    @Transactional
    public UUID verifyEmail(String token) {
        User user = userRepository.findByVerifyToken(token)
                .filter(u -> u.getVerifyExpiresAt() != null
                        && u.getVerifyExpiresAt().isAfter(java.time.Instant.now()))
                .orElseThrow(() -> new NotFoundException("Lien de vérification invalide ou expiré."));
        user.setEmailVerified(true);
        user.setVerifyToken(null);
        user.setVerifyExpiresAt(null);
        log.info("E-mail vérifié (user={})", user.getId());
        audit.recordDetached(AdminAuditService.Actor.of(user),
                AdminAuditAction.EMAIL_VERIFIED, AdminAuditTarget.USER,
                user.getId(), user.getEmail(), null);
        return user.getId();
    }

    /**
     * Édite le profil de l'utilisateur courant. Un changement d'e-mail repasse le compte en
     * « non vérifié » et renvoie un lien de confirmation : sans ça, on pourrait s'attribuer une
     * adresse qu'on ne contrôle pas.
     */
    @Transactional
    public UserResponse updateProfile(UUID userId, UpdateProfileRequest request) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new UnauthorizedException("Session invalide."));
        String email = request.email().trim().toLowerCase();
        String previousEmail = user.getEmail();
        boolean emailChanged = !email.equalsIgnoreCase(user.getEmail());
        if (emailChanged && userRepository.existsByEmailIgnoreCase(email)) {
            throw new ConflictException("Cette adresse e-mail est déjà utilisée.");
        }
        user.setFullName(request.fullName().trim());
        if (request.paceUnit() != null) {
            user.setPaceUnit(request.paceUnit());
        }
        if (emailChanged) {
            user.setEmail(email);
            user.setEmailVerified(false);
            user.setVerifyToken(randomToken());
            user.setVerifyExpiresAt(java.time.Instant.now().plus(7, java.time.temporal.ChronoUnit.DAYS));
            notificationService.notifyEmailVerification(email, user.getFullName(),
                    frontendUrl + "/verify-email/" + user.getVerifyToken());
        }
        log.info("Profil mis à jour (user={}, emailChanged={})", userId, emailChanged);
        if (emailChanged) {
            // Seul le changement d'adresse est consigné : c'est lui qui déplace l'identifiant de
            // connexion et la destination des liens de réinitialisation. Un changement de nom ou
            // d'unité d'allure ne dit rien qu'on viendrait chercher dans un journal.
            audit.record(AdminAuditAction.EMAIL_CHANGED, AdminAuditTarget.USER,
                    userId, email, "Adresse « " + previousEmail + " » → « " + email + " »");
        }
        return UserResponse.from(user);
    }

    /** Changement de mot de passe : l'actuel est exigé (protection contre le vol de session). */
    @Transactional
    public void changePassword(UUID userId, ChangePasswordRequest request) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new UnauthorizedException("Session invalide."));
        if (!passwordEncoder.matches(request.currentPassword(), user.getPasswordHash())) {
            throw new UnauthorizedException("Mot de passe actuel incorrect.");
        }
        user.setPasswordHash(passwordEncoder.encode(request.newPassword()));
        // Toutes les sessions ouvertes tombent : c'est le but d'un changement de mot de passe.
        user.setPasswordChangedAt(java.time.Instant.now());
        refreshTokens.revokeAll(userId);
        log.info("Mot de passe changé (user={}) — sessions antérieures révoquées", userId);
        audit.record(AdminAuditAction.PASSWORD_CHANGED, AdminAuditTarget.USER,
                userId, user.getEmail(), "Sessions antérieures révoquées");
    }

    /** Renvoie un e-mail de vérification au compte courant (s'il n'est pas déjà vérifié). */
    @Transactional
    public void resendVerification(UUID userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new UnauthorizedException("Session invalide."));
        if (user.isEmailVerified() || user.getEmail() == null
                || user.getEmail().endsWith("@athlete.coachrun.local")) {
            return; // déjà vérifié ou compte sans e-mail réel : rien à faire
        }
        user.setVerifyToken(randomToken());
        user.setVerifyExpiresAt(java.time.Instant.now().plus(7, java.time.temporal.ChronoUnit.DAYS));
        notificationService.notifyEmailVerification(user.getEmail(), user.getFullName(),
                frontendUrl + "/verify-email/" + user.getVerifyToken());
        log.info("E-mail de vérification renvoyé (user={})", user.getId());
    }

    /**
     * Le régime d'inscription actif.
     *
     * <p>Une valeur non reconnue vaut {@link RegistrationMode#REQUEST}, le plus fermé des trois :
     * une faute de frappe dans une variable d'environnement ne doit pas ouvrir la création de
     * club à tout venant. Le garde-fou de démarrage refuse d'ailleurs de booter en production sur
     * une valeur inconnue — ce repli couvre les autres profils.</p>
     */
    private RegistrationMode mode() {
        RegistrationMode parsed = RegistrationMode.parse(registrationMode);
        if (parsed == null) {
            log.warn("REGISTRATION_MODE=« {} » non reconnu : repli sur « request ».", registrationMode);
            return RegistrationMode.REQUEST;
        }
        return parsed;
    }

    /**
     * Refuse l'inscription directe quand la plateforme fonctionne sur demandes validées.
     *
     * <p>Le message nomme le chemin à suivre. Un « accès refusé » nu laisserait le candidat
     * conclure que son compte est bloqué, alors qu'il n'en a simplement pas encore.</p>
     */
    private void requireDirectRegistrationAllowed() {
        if (mode() == RegistrationMode.REQUEST) {
            throw new com.coachrun.exception.ForbiddenException(
                    "La création de club passe par une demande validée par l'équipe. "
                            + "Remplissez le formulaire « Créer mon club » : vous recevrez un "
                            + "e-mail dès que votre demande sera étudiée.");
        }
    }

    /**
     * Vérifie le code d'invitation quand l'inscription est fermée. Message explicite : « accès
     * refusé » laisserait le coach invité penser que son compte est bloqué, alors qu'il s'est
     * seulement trompé de code.
     */
    private void requireValidInvitation(String submitted) {
        if (mode() != RegistrationMode.INVITE) {
            return;
        }
        if (!org.springframework.util.StringUtils.hasText(registrationInviteCode)) {
            // Mode fermé sans code configuré : personne ne pourrait s'inscrire. C'est une erreur
            // d'exploitation, pas une faute de l'utilisateur — on la signale comme telle.
            log.error("Inscription en mode « invite » sans REGISTRATION_INVITE_CODE configuré.");
            throw new com.coachrun.exception.ForbiddenException(
                    "Les inscriptions sont momentanément fermées. Contactez l'équipe Darilab.");
        }
        if (submitted == null || !registrationInviteCode.equals(submitted.trim())) {
            throw new com.coachrun.exception.ForbiddenException(
                    "Code d'invitation invalide. La bêta est ouverte sur invitation : "
                            + "utilisez le code reçu par e-mail.");
        }
    }

    private String randomToken() {
        byte[] bytes = new byte[32];
        RESET_RANDOM.nextBytes(bytes);
        return java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    @Transactional
    public AuthResponse login(LoginRequest request) {
        // Verrou par compte : le rate limiting par IP n'arrête pas un attaquant qui répartit ses
        // essais sur plusieurs adresses pour forcer un compte précis.
        java.time.Duration lock = loginAttempts.lockRemaining(request.email());
        if (lock != null) {
            auditLogin(AdminAuditAction.LOGIN_BLOCKED, null, request.email(),
                    "Verrou de compte actif, " + Math.max(1, lock.toSeconds()) + " s restantes");
            throw new com.coachrun.exception.ApiException(
                    org.springframework.http.HttpStatus.TOO_MANY_REQUESTS,
                    "Trop de tentatives — réessayez dans " + Math.max(1, lock.toSeconds()) + " s.");
        }

        User user = userRepository.findByEmailIgnoreCase(request.email()).orElse(null);
        if (user == null || user.getPasswordHash() == null
                || !passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            // Le compteur est alimenté même pour un compte inexistant : sinon la présence d'un
            // verrou révélerait quels e-mails existent.
            loginAttempts.recordFailure(request.email());
            // Le motif distingue les deux formes d'échec, qui ne se lisent pas pareil : des
            // adresses inconnues en rafale sont un balayage, un mot de passe faux répété sur une
            // adresse qui existe est une attaque ciblée. Le mot de passe présenté, lui, n'entre
            // jamais ici — sous aucune forme.
            auditLogin(AdminAuditAction.LOGIN_FAILED, user, request.email(),
                    user == null ? "Aucun compte pour cette adresse" : "Mot de passe incorrect");
            throw new UnauthorizedException("Email ou mot de passe incorrect.");
        }
        if (user.getStatus() == UserStatus.SUSPENDED) {
            auditLogin(AdminAuditAction.LOGIN_FAILED, user, request.email(), "Compte suspendu");
            throw new UnauthorizedException("Ce compte est suspendu.");
        }
        if (mfa.required(user)) {
            // Mot de passe correct, mais pas de session : le second facteur d'abord. Le compteur
            // d'échecs n'est pas remis à zéro ici — il ne le sera qu'après un code juste, sinon un
            // mot de passe volé suffirait à rouvrir indéfiniment des séries d'essais sur le code.
            return AuthResponse.challenge(mfa.start(user));
        }
        loginAttempts.recordSuccess(request.email());
        // Dernière connexion : sans elle, le back-office ne pouvait pas distinguer un compte
        // abandonné d'un compte en cours d'usage avant de proposer de le supprimer. Écriture
        // directe, sans toucher à la version de l'entité : deux connexions simultanées sur le
        // même compte ne se gênent plus. Le @Transactional de cette méthode reste nécessaire, la
        // classe étant en lecture seule.
        userRepository.touchLastLogin(user.getId(), java.time.Instant.now());
        auditLogin(AdminAuditAction.LOGIN_SUCCEEDED, user, request.email(), null);
        return toAuthResponse(user);
    }

    /**
     * Consigne une tentative de connexion, aboutie ou non.
     *
     * <p><b>Pourquoi l'adresse saisie figure en cible même quand aucun compte ne lui correspond.</b>
     * C'est le seul renseignement qui permette de reconnaître un bourrage d'identifiants : une
     * ligne « échec » sans l'adresse visée ne se relie à rien. Le champ est validé en
     * {@code @Email} avant d'arriver ici, donc un mot de passe tapé dans la case e-mail est
     * refusé en amont et n'a aucune chance d'atterrir au journal.</p>
     *
     * <p>Transaction séparée, sans exception : trois des quatre appels sont suivis d'un
     * {@code throw}, qui emporterait une trace jointe à la transaction courante.</p>
     */
    private void auditLogin(AdminAuditAction action, User user, String attemptedEmail, String reason) {
        audit.recordDetached(
                user != null ? AdminAuditService.Actor.of(user) : AdminAuditService.Actor.anonymous(),
                action, AdminAuditTarget.USER,
                user != null ? user.getId() : null,
                user != null ? user.getEmail() : attemptedEmail,
                reason);
    }

    /**
     * Rotation du jeton de rafraîchissement présenté (lu dans le cookie protégé).
     *
     * <p>La rotation ouvre sa propre transaction, validée même quand elle refuse, pour que la
     * révocation d'une session rejouée tienne. Les causes de refus sont journalisées par
     * {@link com.coachrun.security.RefreshTokenService#rotate}.</p>
     */
    // En écriture, et sans annulation sur refus : la révocation de toutes les sessions ci-dessous
    // doit tenir alors même que la méthode refuse (même piège de lecture seule que closeSession).
    @Transactional(noRollbackFor = UnauthorizedException.class)
    public AuthResponse refresh(String rawRefreshToken) {
        var rotation = refreshTokens.rotate(rawRefreshToken);
        User user = userRepository.findById(rotation.userId())
                .orElseThrow(() -> new UnauthorizedException("Compte introuvable."));
        if (user.getStatus() == UserStatus.SUSPENDED) {
            throw new UnauthorizedException("Ce compte est suspendu.");
        }
        if (mfa.required(user) && !mfa.enrolled(user.getId())) {
            // Session ouverte avant que le second facteur ne soit exigé : elle ne se prolonge pas.
            refreshTokens.revokeAll(user.getId());
            throw new UnauthorizedException("Double authentification requise, reconnectez-vous.");
        }
        return new AuthResponse(
                jwtService.generateAccessToken(user),
                rotation.refreshToken(),
                jwtService.getAccessTtlSeconds(),
                UserResponse.from(user));
    }

    /**
     * Second facteur d'un compte qui l'exige : ouvre la session que le mot de passe seul n'a pas
     * ouverte.
     *
     * <p>Les codes faux alimentent le même compteur par compte que les mots de passe faux, et le
     * même verrou progressif : cinq essais par défi ne suffiraient pas, puisqu'un mot de passe
     * volé permettrait d'ouvrir autant de défis qu'on veut.</p>
     */
    @Transactional
    public AuthResponse verifyMfa(String challengeToken, String code) {
        User owner = mfa.challengeOwner(challengeToken).flatMap(userRepository::findById).orElse(null);
        if (owner != null) {
            java.time.Duration lock = loginAttempts.lockRemaining(owner.getEmail());
            if (lock != null) {
                auditLogin(AdminAuditAction.LOGIN_BLOCKED, owner, owner.getEmail(),
                        "Second facteur — verrou de compte actif, " + Math.max(1, lock.toSeconds()) + " s restantes");
                throw new com.coachrun.exception.ApiException(
                        org.springframework.http.HttpStatus.TOO_MANY_REQUESTS,
                        "Trop de tentatives — réessayez dans " + Math.max(1, lock.toSeconds()) + " s.");
            }
        }
        com.coachrun.security.MfaService.Verified verified;
        try {
            verified = mfa.verify(challengeToken, code);
        } catch (com.coachrun.security.MfaService.Rejected rejected) {
            User user = rejected.userId() == null ? null : userRepository.findById(rejected.userId()).orElse(null);
            if (user != null) {
                loginAttempts.recordFailure(user.getEmail());
                auditLogin(AdminAuditAction.MFA_FAILED, user, user.getEmail(),
                        rejected.challengeDead() ? "Défi expiré ou épuisé" : "Code incorrect");
            }
            if (rejected.challengeDead()) {
                // 410 et non 401 : l'écran revient au mot de passe au lieu de redemander un code.
                throw new com.coachrun.exception.ApiException(org.springframework.http.HttpStatus.GONE,
                        "Code expiré ou trop d'essais : reconnectez-vous.");
            }
            throw new UnauthorizedException("Code incorrect.");
        }
        User user = userRepository.findById(verified.userId())
                .orElseThrow(() -> new UnauthorizedException("Compte introuvable."));
        if (user.getStatus() == UserStatus.SUSPENDED) {
            auditLogin(AdminAuditAction.LOGIN_FAILED, user, user.getEmail(), "Compte suspendu");
            throw new UnauthorizedException("Ce compte est suspendu.");
        }
        loginAttempts.recordSuccess(user.getEmail());
        if (verified.enrolledNow()) {
            // Les sessions ouvertes avant l'enrôlement l'ont été sans second facteur : elles tombent.
            refreshTokens.revokeAll(user.getId());
            auditLogin(AdminAuditAction.MFA_ENROLLED, user, user.getEmail(), "Sessions antérieures fermées");
        }
        if (verified.usedRecoveryCode()) {
            auditLogin(AdminAuditAction.MFA_RECOVERY_CODE_USED, user, user.getEmail(), null);
        }
        userRepository.touchLastLogin(user.getId(), java.time.Instant.now());
        auditLogin(AdminAuditAction.LOGIN_SUCCEEDED, user, user.getEmail(), "Avec second facteur");
        AuthResponse session = openSession(user);
        return verified.enrolledNow()
                ? new AuthResponse(session.accessToken(), session.refreshToken(), session.expiresIn(),
                        session.user(), null, verified.recoveryCodes())
                : session;
    }

    /**
     * Déconnexion d'une session précise (celle du cookie), sans toucher aux autres appareils.
     *
     * <p>Transaction en écriture explicite : la classe est en lecture seule par défaut, et
     * PostgreSQL y refusait la révocation (500 au logout, session laissée ouverte). Couvert par
     * {@code LogoutOnPostgresTest}.</p>
     */
    @Transactional
    public void closeSession(String rawRefreshToken) {
        refreshTokens.revokeSession(rawRefreshToken);
    }

    /**
     * Onboarding athlète par lien magique : valide le token, crée (ou réutilise) le compte
     * ATHLETE rattaché à l'athlète, puis émet les jetons. Sans mot de passe.
     */
    @Transactional
    public AuthResponse acceptInvitation(String token, boolean healthDataConsent,
                                         boolean termsAccepted, String email, String password) {
        Athlete athlete = athleteRepository.findByInviteToken(token)
                .filter(a -> a.getInviteExpiresAt() != null
                        && a.getInviteExpiresAt().isAfter(java.time.Instant.now()))
                .orElseThrow(() -> new NotFoundException("Invitation invalide ou expirée."));

        if (healthDataConsent && athlete.getHealthDataConsentAt() == null) {
            athlete.setHealthDataConsentAt(java.time.Instant.now());
        }

        // Identifiant de connexion : e-mail fourni, sinon e-mail de l'athlète, sinon adresse interne.
        String provided = org.springframework.util.StringUtils.hasText(email) ? email.trim().toLowerCase() : null;
        String existing = org.springframework.util.StringUtils.hasText(athlete.getEmail())
                ? athlete.getEmail().toLowerCase() : null;
        String loginEmail = provided != null ? provided
                : (existing != null ? existing : "ath-" + athlete.getId() + "@athlete.coachrun.local");

        User user = userRepository.findByAthleteId(athlete.getId()).orElse(null);
        // Première activation, par opposition à un lien rejoué : seule la première intéresse le
        // coach, qui attend de savoir quand il peut commencer à poser des séances.
        boolean firstActivation = user == null;
        if (user == null) {
            user = new User();
            user.setSignupSource(SignupSource.INVITATION);
            user.setFullName(athlete.getFirstName() + " " + athlete.getLastName());
            user.setRole(UserRole.ATHLETE);
            user.setClub(athlete.getClub());
            user.setAthlete(athlete);
        }
        // Anti-collision : un autre compte ne doit pas déjà porter cet e-mail réel.
        if (!loginEmail.endsWith("@athlete.coachrun.local")) {
            User other = userRepository.findByEmailIgnoreCase(loginEmail).orElse(null);
            if (other != null && !other.getId().equals(user.getId())) {
                throw new ConflictException("Un compte existe déjà avec cet e-mail.");
            }
        }
        user.setEmail(loginEmail);
        user.setStatus(UserStatus.ACTIVE);
        if (org.springframework.util.StringUtils.hasText(password)) {
            user.setPasswordHash(passwordEncoder.encode(password));
        }
        // Preuve de consentement aux CGU, au même titre que pour un coach. Elle manquait pour les
        // athlètes : l'avertissement santé et la clause de bêta ne leur étaient pas opposables.
        if (termsAccepted && user.getTermsAcceptedAt() == null) {
            user.setTermsAcceptedAt(java.time.Instant.now());
        }
        user = userRepository.save(user);
        if (provided != null && existing == null) {
            athlete.setEmail(loginEmail);
        }

        athlete.setStatus(AthleteStatus.ACTIVE);
        athlete.setInviteToken(null);
        athlete.setInviteExpiresAt(null);
        if (firstActivation) {
            notificationService.notifyAthleteJoined(athlete);
        }
        audit.recordDetached(AdminAuditService.Actor.of(user),
                AdminAuditAction.INVITATION_ACCEPTED, AdminAuditTarget.USER,
                user.getId(), user.getEmail(),
                (firstActivation ? "Première activation" : "Lien rejoué")
                        + ", consentement santé " + (healthDataConsent ? "donné" : "refusé"));
        return toAuthResponse(user);
    }

    /** Infos publiques d'une invitation coach (page d'acceptation). */
    public com.coachrun.dto.response.CoachInvitationInfoResponse coachInvitationInfo(String token) {
        User user = requireCoachInvite(token);
        String clubName = user.getClub() != null ? user.getClub().getName() : null;
        return new com.coachrun.dto.response.CoachInvitationInfoResponse(
                user.getEmail(), user.getFullName(), clubName);
    }

    /** Acceptation d'une invitation coach : définit le mot de passe et active le compte. */
    @Transactional
    public AuthResponse acceptCoachInvitation(String token, String password, String fullName,
                                              Boolean termsAccepted) {
        User user = requireCoachInvite(token);
        user.setPasswordHash(passwordEncoder.encode(password));
        if (org.springframework.util.StringUtils.hasText(fullName)) {
            user.setFullName(fullName.trim());
        }
        if (Boolean.TRUE.equals(termsAccepted)) {
            user.setTermsAcceptedAt(java.time.Instant.now());
        }
        user.setStatus(UserStatus.ACTIVE);
        user.setInviteToken(null);
        user.setInviteExpiresAt(null);
        log.info("Invitation coach acceptée (user={})", user.getId());
        audit.recordDetached(AdminAuditService.Actor.of(user),
                AdminAuditAction.INVITATION_ACCEPTED, AdminAuditTarget.USER,
                user.getId(), user.getEmail(),
                "Invitation coach" + (user.getClub() != null
                        ? ", club « " + user.getClub().getName() + " »" : ""));
        return toAuthResponse(user);
    }

    /**
     * Demande de réinitialisation : envoie un lien si un compte avec e-mail réel existe. Ne révèle
     * jamais l'existence du compte (réponse identique dans tous les cas).
     */
    @Transactional
    public void requestPasswordReset(String email) {
        if (!org.springframework.util.StringUtils.hasText(email)) {
            return;
        }
        userRepository.findByEmailIgnoreCase(email.trim().toLowerCase()).ifPresent(u -> {
            if (u.getEmail() == null || u.getEmail().endsWith("@athlete.coachrun.local")) {
                return; // compte sans e-mail réel (athlète lien magique) → pas de reset par e-mail
            }
            byte[] bytes = new byte[32];
            RESET_RANDOM.nextBytes(bytes);
            String token = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
            u.setResetToken(token);
            u.setResetExpiresAt(java.time.Instant.now().plus(2, java.time.temporal.ChronoUnit.HOURS));
            notificationService.notifyPasswordReset(u.getEmail(), u.getFullName(),
                    frontendUrl + "/reset-password/" + token);
            log.info("Réinitialisation de mot de passe demandée (user={})", u.getId());
            audit.recordDetached(AdminAuditService.Actor.of(u),
                    AdminAuditAction.PASSWORD_RESET_REQUESTED, AdminAuditTarget.USER,
                    u.getId(), u.getEmail(), "Lien valable 2 h");
        });
    }

    /** Vrai si le jeton de réinitialisation est valide et non expiré. */
    public boolean resetTokenValid(String token) {
        return userRepository.findByResetToken(token)
                .filter(u -> u.getResetExpiresAt() != null
                        && u.getResetExpiresAt().isAfter(java.time.Instant.now()))
                .isPresent();
    }

    /** Applique le nouveau mot de passe et ouvre une session. */
    @Transactional
    public AuthResponse resetPassword(String token, String password) {
        User user = userRepository.findByResetToken(token)
                .filter(u -> u.getResetExpiresAt() != null
                        && u.getResetExpiresAt().isAfter(java.time.Instant.now()))
                .orElseThrow(() -> new NotFoundException("Lien de réinitialisation invalide ou expiré."));
        user.setPasswordHash(passwordEncoder.encode(password));
        user.setStatus(UserStatus.ACTIVE);
        user.setResetToken(null);
        user.setResetExpiresAt(null);
        // Un reset sert souvent à reprendre la main sur un compte compromis : les jetons déjà
        // émis (refresh : 30 jours) doivent cesser de valoir, sinon l'intrus reste connecté.
        user.setPasswordChangedAt(java.time.Instant.now());
        refreshTokens.revokeAll(user.getId());
        log.info("Mot de passe réinitialisé (user={}) — sessions antérieures révoquées", user.getId());
        audit.recordDetached(AdminAuditService.Actor.of(user),
                AdminAuditAction.PASSWORD_RESET_COMPLETED, AdminAuditTarget.USER,
                user.getId(), user.getEmail(), "Par lien e-mail — sessions antérieures révoquées");
        return toAuthResponse(user);
    }

    private User requireCoachInvite(String token) {
        return userRepository.findByInviteToken(token)
                .filter(u -> u.getInviteExpiresAt() != null
                        && u.getInviteExpiresAt().isAfter(java.time.Instant.now()))
                .orElseThrow(() -> new NotFoundException("Invitation invalide ou expirée."));
    }

    /**
     * Déconnexion : périme tous les jetons du compte émis jusqu'ici.
     *
     * <p>La liste noire en mémoire ne couvrait que l'access token présenté, et disparaissait au
     * premier redéploiement. Le refresh token — trente jours — restait donc valable côté serveur :
     * se déconnecter effaçait une copie locale, sans rien fermer.</p>
     *
     * <p>La révocation vaut pour <b>tous</b> les appareils du compte. C'est un choix : conserver
     * une granularité par appareil demanderait de stocker un jeton par session, alors que la
     * déconnexion est justement le moment où l'on veut être certain que plus rien ne traîne.</p>
     *
     * <p>Les abonnements push partent avec. Le navigateur prévenait déjà le serveur avant de se
     * déconnecter, mais au mieux : hors ligne ou session déjà expirée, l'appel échouait en
     * silence et l'appareil continuait d'afficher « Retour de votre coach — <i>titre de
     * séance</i> » pour le compte précédent. Sur un téléphone partagé, c'est l'entraînement de
     * quelqu'un d'autre qui s'affiche sur l'écran verrouillé. Révoquer les jetons sans couper le
     * canal qui, lui, continue de parler à l'appareil serait une demi-déconnexion.</p>
     */
    @Transactional
    public void logout(UUID userId) {
        userRepository.findById(userId)
                .ifPresent(user -> user.setSessionsInvalidatedAt(java.time.Instant.now()));
        refreshTokens.revokeAll(userId);
        pushNotificationService.unsubscribeUser(userId);
        log.info("Déconnexion (user={}) — sessions antérieures révoquées", userId);
        audit.record(AdminAuditAction.LOGOUT, AdminAuditTarget.USER, userId, null,
                "Sessions et abonnements push révoqués");
    }

    public UserResponse currentUser(UUID userId) {
        return userRepository.findById(userId)
                .map(UserResponse::from)
                .orElseThrow(() -> new UnauthorizedException("Session invalide."));
    }

    /**
     * Les jetons d'un compte qui vient d'être créé ailleurs.
     *
     * <p>Exposé pour l'inscription libre d'un athlète, qui crée son compte dans son propre service
     * — le sien n'ouvre ni club ni fiche, et n'a donc rien à faire ici — mais doit rendre une
     * session comme n'importe quelle inscription. Fabriquer les jetons en double aurait fini par
     * produire deux durées de vie différentes.</p>
     */
    public AuthResponse tokensFor(User user) {
        return toAuthResponse(user);
    }

    /**
     * Fin d'un parcours qui prouve l'identité (inscription, invitation, mot de passe réinitialisé).
     * Pour un compte soumis au second facteur, ce n'est pas encore une session : un défi.
     */
    private AuthResponse toAuthResponse(User user) {
        if (mfa.required(user)) {
            return AuthResponse.challenge(mfa.start(user));
        }
        return openSession(user);
    }

    private AuthResponse openSession(User user) {
        return new AuthResponse(
                jwtService.generateAccessToken(user),
                refreshTokens.issue(user),
                jwtService.getAccessTtlSeconds(),
                UserResponse.from(user));
    }

}
