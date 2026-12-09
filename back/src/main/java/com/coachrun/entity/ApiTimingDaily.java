package com.coachrun.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDate;

/**
 * Temps de réponse de l'API, agrégés par jour, version et route (modèle Spring, sans
 * identifiant). Les tranches permettent d'estimer un 95e centile sans garder chaque mesure.
 * Aucune donnée personnelle ; purgé au bout de 90 jours.
 */
@Getter
@Setter
@Entity
@NoArgsConstructor
@Table(name = "api_timing_daily",
        uniqueConstraints = @UniqueConstraint(name = "uq_api_timing_day_version_route",
                columnNames = {"timing_day", "app_version", "method", "route"}))
public class ApiTimingDaily extends BaseEntity {

    @Column(name = "timing_day", nullable = false)
    private LocalDate timingDay;

    @Column(name = "app_version", nullable = false, length = 32)
    private String appVersion;

    @Column(name = "method", nullable = false, length = 8)
    private String method;

    @Column(name = "route", nullable = false, length = 200)
    private String route;

    @Column(name = "calls", nullable = false)
    private long calls;

    @Column(name = "total_ms", nullable = false)
    private long totalMs;

    @Column(name = "max_ms", nullable = false)
    private long maxMs;

    @Column(name = "server_errors", nullable = false)
    private long serverErrors;

    @Column(name = "under_100", nullable = false)
    private long under100;

    @Column(name = "under_300", nullable = false)
    private long under300;

    @Column(name = "under_1000", nullable = false)
    private long under1000;

    @Column(name = "under_3000", nullable = false)
    private long under3000;

    @Column(name = "over_3000", nullable = false)
    private long over3000;
}
