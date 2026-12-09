package com.coachrun.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.UUID;

/** La cible que l'équipe se fixe pour un indicateur du cockpit (« 60 % de retours »). */
@Getter
@Setter
@Entity
@NoArgsConstructor
@Table(name = "admin_targets")
public class AdminTarget extends BaseEntity {

    /** Clé de l'indicateur, celle du cockpit ({@code coaches-active}, {@code feedback-rate}…). */
    @Column(name = "metric", nullable = false, length = 40, unique = true)
    private String metric;

    @Column(name = "target_value", nullable = false)
    private double targetValue;

    @Column(name = "updated_by")
    private UUID updatedBy;
}
