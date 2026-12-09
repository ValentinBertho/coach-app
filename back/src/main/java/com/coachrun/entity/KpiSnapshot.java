package com.coachrun.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDate;

/**
 * Photo d'un indicateur pour une semaine (lundi). Prise chaque lundi par
 * {@link com.coachrun.scheduler.KpiSnapshotScheduler} : elle garde la trace des chiffres qui n'ont
 * pas d'historique en base (clubs payants, totaux) et prolonge les courbes au-delà de 12 semaines.
 */
@Getter
@Setter
@Entity
@NoArgsConstructor
@Table(name = "kpi_snapshots")
public class KpiSnapshot extends BaseEntity {

    @Column(name = "week_start", nullable = false)
    private LocalDate weekStart;

    @Column(name = "metric", nullable = false, length = 40)
    private String metric;

    @Column(name = "metric_value")
    private Double value;
}
