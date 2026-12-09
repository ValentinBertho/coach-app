package com.coachrun.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDate;

/**
 * Compteur anonyme d'un jour (« 12 essais ouverts le 9 décembre »). Aucun lien avec un compte :
 * un essai est supprimé au bout de 24 heures, seul ce nombre reste pour mesurer la conversion.
 */
@Getter
@Setter
@Entity
@NoArgsConstructor
@Table(name = "funnel_counters")
public class FunnelCounter extends BaseEntity {

    @Column(name = "counter_day", nullable = false)
    private LocalDate day;

    @Column(name = "kind", nullable = false, length = 32)
    private String kind;

    @Column(name = "counter_value", nullable = false)
    private long value;
}
