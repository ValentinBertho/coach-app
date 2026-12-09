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
 * Temps actif passé sur un écran, par jour et par compte.
 *
 * <p><b>Pourquoi elle existe.</b> Le back-office savait si quelqu'un venait (dernière visite), pas
 * ce qu'il faisait une fois là. Les questions de produit — quels écrans servent, lesquels
 * personne n'ouvre, où un coach passe ses lundis matin — se tranchaient au jugé.</p>
 *
 * <p><b>Ce qu'elle ne contient pas.</b> Ni l'URL réelle, ni identifiant d'athlète ou de séance, ni
 * contenu : la route est le <i>modèle</i> déclaré dans le routeur ({@code /coach/athletes/:id}).
 * Une ligne par (jour, compte, écran), cumulée : on ne reconstitue pas un parcours minute par
 * minute. Ni les comptes d'administration ni les sessions empruntées ne sont mesurés. Purgée au
 * bout de {@code app.usage.retention-days} jours, supprimée avec le compte.</p>
 */
@Getter
@Setter
@Entity
@NoArgsConstructor
@Table(name = "page_usage_daily",
        uniqueConstraints = @UniqueConstraint(name = "uq_page_usage_day_user_route",
                columnNames = {"usage_day", "user_id", "route"}))
public class PageUsageDaily extends BaseEntity {

    @Column(name = "usage_day", nullable = false)
    private LocalDate day;

    /** Identifiant seul : la ligne est purgée par cascade SQL avec le compte. */
    @Column(name = "user_id", nullable = false)
    private UUID userId;

    /** Rôle au moment de la mesure : un coach et un athlète n'ont pas les mêmes écrans. */
    @Column(name = "role", nullable = false, length = 24)
    private String role;

    @Column(name = "route", nullable = false, length = 160)
    private String route;

    /** Nombre d'arrivées sur l'écran. */
    @Column(name = "views", nullable = false)
    private int views;

    /** Secondes actives cumulées. */
    @Column(name = "seconds", nullable = false)
    private long seconds;
}
