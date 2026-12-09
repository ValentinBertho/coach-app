package com.coachrun.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDate;
import java.util.UUID;

/**
 * Un jour où un compte s'est servi de l'application. Ni heure, ni écran : seulement le jour.
 *
 * <p>C'est la seule mesure qui permette une rétention par cohorte : {@code users.last_seen_at} ne
 * garde que la dernière visite, et ne dit donc pas si quelqu'un est revenu la quatrième semaine.
 * Écrit au plus une fois par jour et par compte ({@code UserActivityTracker}), purgé au bout de
 * 13 mois, supprimé avec le compte.</p>
 */
@Getter
@Setter
@Entity
@NoArgsConstructor
@Table(name = "user_activity_days",
        uniqueConstraints = @UniqueConstraint(name = "uq_user_activity_day", columnNames = {"user_id", "activity_day"}))
public class UserActivityDay extends BaseEntity {

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "activity_day", nullable = false)
    private LocalDate activityDay;
}
