package com.coachrun.entity;

import com.coachrun.entity.enums.ErrorEventSource;
import com.coachrun.entity.enums.ErrorEventStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

/**
 * Une erreur, regroupée : toutes les occurrences d'un même défaut partagent une ligne.
 *
 * <p><b>Pourquoi elle existe.</b> Les erreurs partaient dans les journaux (Better Stack, Sentry
 * quand il est configuré) : utiles pour enquêter, inutiles pour <i>traiter</i>. Rien ne disait ce
 * qui avait déjà été regardé, ni si un défaut corrigé était revenu. Cette table est une file :
 * à traiter, résolue, ignorée — et une erreur résolue qui réapparaît se rouvre d'elle-même.</p>
 *
 * <p><b>Regroupement.</b> L'empreinte combine la source, le logger, le <i>modèle</i> du message
 * (avant substitution des paramètres), la classe d'exception et la première ligne de notre code
 * dans la pile. Deux 500 sur deux séances différentes font une seule ligne ; deux défauts
 * distincts derrière le même message générique en font deux.</p>
 *
 * <p><b>Données personnelles.</b> On garde le dernier compte touché (pour pouvoir le recontacter)
 * et le dernier navigateur, rien de plus. Le chemin est normalisé (identifiants remplacés par
 * {@code {id}}). Les erreurs closes sont purgées au bout de 90 jours.</p>
 */
@Getter
@Setter
@Entity
@NoArgsConstructor
@Table(name = "error_events")
public class ErrorEvent extends BaseEntity {

    @Column(name = "fingerprint", nullable = false, length = 64, unique = true)
    private String fingerprint;

    @Enumerated(EnumType.STRING)
    @Column(name = "source", nullable = false, length = 16)
    private ErrorEventSource source;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 16)
    private ErrorEventStatus status = ErrorEventStatus.OPEN;

    /** Résumé lisible : le modèle du message, ou le nom et le message de l'erreur navigateur. */
    @Column(name = "title", nullable = false, length = 300)
    private String title;

    @Column(name = "logger", length = 255)
    private String logger;

    @Column(name = "exception_class", length = 255)
    private String exceptionClass;

    @Column(name = "last_message", length = 1000)
    private String lastMessage;

    @Column(name = "stack_trace", columnDefinition = "text")
    private String stackTrace;

    @Column(name = "last_path", length = 255)
    private String lastPath;

    @Column(name = "last_method", length = 8)
    private String lastMethod;

    @Column(name = "last_correlation_id", length = 64)
    private String lastCorrelationId;

    @Column(name = "last_app_version", length = 32)
    private String lastAppVersion;

    @Column(name = "last_user_agent", length = 255)
    private String lastUserAgent;

    @Column(name = "last_user_id")
    private UUID lastUserId;

    @Column(name = "occurrences", nullable = false)
    private long occurrences;

    @Column(name = "first_seen_at", nullable = false)
    private Instant firstSeenAt;

    @Column(name = "last_seen_at", nullable = false)
    private Instant lastSeenAt;

    @Column(name = "resolved_at")
    private Instant resolvedAt;

    /** Vrai quand une erreur marquée résolue est revenue : une régression, à regarder d'abord. */
    @Column(name = "reopened", nullable = false)
    private boolean reopened;

    /** Note de traitement (« corrigé dans #283 », « bruit d'un robot »). */
    @Column(name = "note", length = 1000)
    private String note;

    /**
     * Compteur d'occurrences au début de la fenêtre d'alerte en cours (une heure). {@code null}
     * pour une erreur jamais examinée : la fenêtre part alors de sa première apparition, à zéro.
     */
    @Column(name = "alert_baseline")
    private Long alertBaseline;

    @Column(name = "alert_baseline_at")
    private Instant alertBaselineAt;

    /** Dernière alerte envoyée pour ce pic : une seule toutes les 6 heures par erreur. */
    @Column(name = "alerted_at")
    private Instant alertedAt;
}
