package com.coachrun.entity;

import com.coachrun.entity.enums.UserRole;
import com.coachrun.entity.enums.UserStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.JoinTable;
import jakarta.persistence.ManyToMany;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.HashSet;
import java.util.Set;

/**
 * Compte utilisateur (coach, head coach, athlète, admin). Rattaché à un club
 * (tenant), sauf PLATFORM_ADMIN. Le scoping multi-tenant se fait par {@code clubId}.
 */
@Getter
@Setter
@Entity
@NoArgsConstructor
@Table(name = "users")
public class User extends BaseEntity {

    @Column(name = "email", nullable = false, unique = true)
    private String email;

    @Column(name = "password_hash")
    private String passwordHash;

    @Column(name = "full_name", nullable = false)
    private String fullName;

    @Enumerated(EnumType.STRING)
    @Column(name = "role", nullable = false, length = 32)
    private UserRole role;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 32)
    private UserStatus status = UserStatus.ACTIVE;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "club_id")
    private Club club;

    /**
     * Clubs additionnels du coach (en plus du club principal {@link #club}).
     * Ouverture many-to-many : un coach peut intervenir dans plusieurs clubs.
     */
    @ManyToMany(fetch = FetchType.LAZY)
    @JoinTable(name = "user_clubs",
            joinColumns = @JoinColumn(name = "user_id"),
            inverseJoinColumns = @JoinColumn(name = "club_id"))
    private Set<Club> additionalClubs = new HashSet<>();

    /** Présent uniquement pour les comptes ATHLETE (onboarding par lien magique). */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "athlete_id")
    private Athlete athlete;

    /** Invitation coach (lien magique) : jeton et expiration ; nuls une fois acceptée. */
    @Column(name = "invite_token", length = 64, unique = true)
    private String inviteToken;

    @Column(name = "invite_expires_at")
    private java.time.Instant inviteExpiresAt;

    /** Préférences de notification (l'in-app reste toujours actif). */
    /** Unité d'affichage des allures (préférence personnelle, pas un réglage club). */
    @Enumerated(EnumType.STRING)
    @Column(name = "pace_unit", nullable = false, length = 8)
    private com.coachrun.entity.enums.PaceUnit paceUnit = com.coachrun.entity.enums.PaceUnit.PACE;

    @Column(name = "notify_email_enabled", nullable = false)
    private boolean notifyEmailEnabled = true;

    @Column(name = "notify_push_enabled", nullable = false)
    private boolean notifyPushEnabled = true;

    /**
     * Texte du message dans la notification push, « comme sur WhatsApp ». Sans lui, il fallait
     * ouvrir l'app pour savoir si un message appelait une réponse. Coupable par chacun : une
     * conversation coach ↔ athlète parle parfois de douleur, sur un écran que d'autres voient.
     */
    @Column(name = "notify_message_preview", nullable = false)
    private boolean notifyMessagePreview = true;

    /**
     * Heure habituelle de séance de l'athlète : point d'ancrage du rappel « Ta séance est
     * finie ? », envoyé 2 h après. Nulle = pas de rappel de débriefing (opt-out par l'heure).
     */
    @Column(name = "usual_session_time")
    private java.time.LocalTime usualSessionTime = java.time.LocalTime.of(18, 0);

    /**
     * Catégories dont le <b>push</b> est coupé, en liste séparée par des virgules
     * ({@code PROGRAMME,MESSAGES}). Vide = tout passe, ce qui est le réglage par défaut.
     *
     * <p>Une colonne unique plutôt qu'un booléen par famille : ajouter une catégorie ne demande
     * alors ni migration ni colonne morte pour les comptes existants. Le format est un détail
     * d'entreposage — {@link #mutedCategories()} et {@link #setMutedCategories} sont la seule
     * porte d'entrée, et l'énumération reste la source de vérité.</p>
     */
    @Column(name = "notify_muted_categories", length = 255)
    private String notifyMutedCategories;

    /**
     * Début et fin des heures de silence, dans le fuseau de l'application. Pendant cette plage,
     * aucune notification système n'est émise — le centre de notifications, lui, continue de se
     * remplir : on retire l'interruption, jamais l'information.
     *
     * <p>Réglé par défaut sur 22 h – 7 h. Un commentaire de coach écrit à 23 h 40 faisait vibrer
     * le téléphone de son athlète, ce qu'aucune des deux parties ne demandait. Mettre les deux
     * bornes à la même heure désactive le silence.</p>
     */
    @Column(name = "notify_quiet_start")
    private java.time.LocalTime notifyQuietStart = java.time.LocalTime.of(22, 0);

    @Column(name = "notify_quiet_end")
    private java.time.LocalTime notifyQuietEnd = java.time.LocalTime.of(7, 0);

    /**
     * Fuseau de l'utilisateur (identifiant IANA, ex. {@code America/New_York}). {@code null} =
     * celui de l'application, ce qui couvre la quasi-totalité des comptes.
     *
     * <p>Sert d'abord aux heures de silence : c'est là que l'erreur se paie le plus cher, un
     * athlète expatrié étant réveillé la nuit par une plage calculée à Paris.</p>
     */
    @Column(name = "timezone", length = 64)
    private String timezone;

    /**
     * Fuseau effectif, avec repli sur celui fourni. Un identifiant devenu invalide — fuseau
     * renommé, saisie corrompue — ne doit pas faire échouer une notification : on retombe sur le
     * fuseau de l'application, qui est le comportement d'avant.
     */
    public java.time.ZoneId zoneOr(java.time.ZoneId fallback) {
        if (timezone == null || timezone.isBlank()) {
            return fallback;
        }
        try {
            return java.time.ZoneId.of(timezone);
        } catch (java.time.DateTimeException ex) {
            return fallback;
        }
    }

    /** Catégories coupées, décodées. Jamais {@code null}. */
    public java.util.Set<com.coachrun.entity.enums.NotificationCategory> mutedCategories() {
        if (notifyMutedCategories == null || notifyMutedCategories.isBlank()) {
            return java.util.EnumSet.noneOf(com.coachrun.entity.enums.NotificationCategory.class);
        }
        java.util.Set<com.coachrun.entity.enums.NotificationCategory> out =
                java.util.EnumSet.noneOf(com.coachrun.entity.enums.NotificationCategory.class);
        for (String raw : notifyMutedCategories.split(",")) {
            String name = raw.trim();
            if (name.isEmpty()) {
                continue;
            }
            try {
                out.add(com.coachrun.entity.enums.NotificationCategory.valueOf(name));
            } catch (IllegalArgumentException ignored) {
                // Catégorie retirée du produit depuis : la préférence n'a plus d'objet.
            }
        }
        return out;
    }

    /** Remplace les catégories coupées (l'ordre de l'énumération rend la valeur stable en base). */
    public void setMutedCategories(java.util.Set<com.coachrun.entity.enums.NotificationCategory> categories) {
        if (categories == null || categories.isEmpty()) {
            this.notifyMutedCategories = null;
            return;
        }
        this.notifyMutedCategories = java.util.EnumSet.copyOf(categories).stream()
                .map(Enum::name)
                .collect(java.util.stream.Collectors.joining(","));
    }

    /** Réinitialisation de mot de passe : jeton et expiration ; nuls une fois utilisé. */
    @Column(name = "reset_token", length = 64, unique = true)
    private String resetToken;

    @Column(name = "reset_expires_at")
    private java.time.Instant resetExpiresAt;

    /**
     * Vérification d'e-mail (inscription coach). Vrai par défaut (comptes seedés / athlètes via
     * lien magique) ; passé à faux à l'inscription jusqu'à confirmation du lien.
     */
    @Column(name = "email_verified", nullable = false)
    private boolean emailVerified = true;

    @Column(name = "verify_token", length = 64, unique = true)
    private String verifyToken;

    @Column(name = "verify_expires_at")
    private java.time.Instant verifyExpiresAt;

    /** Preuve de consentement RGPD : acceptation des CGU / politique de confidentialité. */
    @Column(name = "terms_accepted_at")
    private java.time.Instant termsAcceptedAt;

    /**
     * Date du dernier changement de mot de passe. Tout jeton (accès ou rafraîchissement) émis
     * avant est rejeté : sans ça, un reset ne chassait pas la session qu'il était censé chasser —
     * le refresh token vole pendant 30 jours.
     */
    @Column(name = "password_changed_at")
    private java.time.Instant passwordChangedAt;

    /**
     * Date de la dernière révocation volontaire des sessions (déconnexion).
     *
     * <p>Même rôle que {@link #passwordChangedAt}, pour un geste différent : la déconnexion ne
     * révoquait que l'access token, via une liste noire en mémoire. Le refresh token restait
     * valable trente jours côté serveur — seule sa copie locale disparaissait — et un
     * redéploiement vidait la liste noire, ressuscitant tous les jetons déjà rotés.</p>
     *
     * <p>Conséquence assumée : se déconnecter ferme la session sur <b>tous</b> les appareils du
     * compte. C'est le comportement sûr, et le seul qui tienne sans stocker un jeton par
     * appareil.</p>
     */
    @Column(name = "sessions_invalidated_at")
    private java.time.Instant sessionsInvalidatedAt;

    /**
     * Dernière connexion par mot de passe. {@code null} pour un compte qui ne s'est jamais
     * connecté — un athlète invité qui n'a pas suivi son lien, par exemple, ce que le back-office
     * affiche « jamais connecté » plutôt que d'inventer une date.
     */
    @Column(name = "last_login_at")
    private java.time.Instant lastLoginAt;

    /**
     * Dernière requête authentifiée, à un quart d'heure près (cf. {@code UserActivityTracker}).
     *
     * <p>Distincte de {@link #lastLoginAt} : une session PWA reste ouverte des semaines sans
     * nouvelle connexion, si bien que la date de connexion seule faisait passer pour inactifs les
     * comptes les plus assidus. C'est cette colonne, et elle seule, qui répond à « combien
     * d'utilisateurs actifs cette semaine ».</p>
     */
    @Column(name = "last_seen_at")
    private java.time.Instant lastSeenAt;

    /**
     * Dernier {@code User-Agent} vu pour ce compte, brut.
     *
     * <p>On garde la matière, pas le verdict : « mobile ou ordinateur » se dérive à la lecture.
     * Figer le classement en base le rendrait faux le jour où la règle s'affine, et il faudrait
     * réécrire des lignes pour le corriger — ce que §4 bis interdit.</p>
     *
     * <p>Écrit par {@code UserActivityTracker}, donc au plus une fois par quart d'heure.</p>
     */
    @Column(name = "last_user_agent", length = 255)
    private String lastUserAgent;

    /**
     * Version du front que ce compte faisait tourner à sa dernière visite, annoncée par
     * l'en-tête {@code X-App-Version}.
     *
     * <p>Le front est une PWA à service worker : un téléphone peut rester des jours sur une
     * version antérieure. Sans ce champ, « ça ne marche pas » est ininterprétable — et la
     * question « tu es sur quelle version ? » n'a pas de destinataire capable d'y répondre.</p>
     */
    @Column(name = "last_app_version", length = 32)
    private String lastAppVersion;

    /**
     * D'où vient l'inscription : {@code annuaire}, {@code invitation}, {@code essai},
     * {@code recherche}, {@code reseaux}, {@code lien}, {@code campagne}, {@code accueil},
     * {@code admin}. {@code null} pour les comptes antérieurs à la 0.9.0.
     */
    /**
     * Comment l'app tournait à la dernière visite : {@code standalone} (installée sur l'écran
     * d'accueil) ou {@code browser} (onglet de navigateur). Dit par le front (en-tête
     * {@code X-App-Display}), qu'un {@code User-Agent} ne distingue pas.
     */
    @Column(name = "last_display_mode", length = 16)
    private String lastDisplayMode;

    @Column(name = "signup_source", length = 40)
    private String signupSource;

    /** Le détail de cette origine : site d'où vient le lien, campagne, page d'arrivée. */
    @Column(name = "signup_detail", length = 160)
    private String signupDetail;
}
