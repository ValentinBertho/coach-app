package com.coachrun.entity;

import com.coachrun.entity.enums.ClubStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Club = tenant principal de la plateforme (ou club implicite pour un coach solo).
 * Entité minimale créée pour valider la chaîne Liquibase / JPA (cf. changeset 001).
 */
@Getter
@Setter
@Entity
@NoArgsConstructor
@Table(name = "clubs")
public class Club extends BaseEntity {

    @Column(name = "name", nullable = false)
    private String name;

    @Column(name = "slug", nullable = false, unique = true)
    private String slug;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 32)
    private ClubStatus status = ClubStatus.ACTIVE;

    /**
     * Vrai quand cet espace est celui d'un <b>coach indépendant</b>, et non d'un club.
     *
     * <p>Ne porte aucun droit : le club reste le tenant, avec ses membres, ses zones et sa
     * bibliothèque. Il décide seulement du <b>vocabulaire</b>. La plateforme s'adresse aux coachs
     * indépendants autant qu'aux clubs, mais leur parlait à tous de « club » — nom de club
     * obligatoire à l'inscription, entrée « Club » dans la navigation, périmètre « Tout le club »,
     * bilan « Ta semaine de club ». Pour un indépendant, ces mots décrivent une organisation qui
     * n'existe pas, et c'est la première chose qu'il lit du produit.</p>
     */
    @Column(name = "solo_practice", nullable = false)
    private boolean soloPractice = false;

    /**
     * Espace d'essai jetable : date à laquelle il est supprimé (cf. {@code TrialService}).
     * Nulle pour tout vrai club.
     */
    /**
     * Espace personnel d'un athlète : créé à son inscription, sans coach ni membre. Sa fiche
     * personnelle y vit, avec sa montre et son historique, tant qu'aucun coach ne le suit. Tenu à
     * l'écart des listes et des compteurs du back-office, comme les espaces d'essai.
     */
    @Column(name = "personal", nullable = false)
    private boolean personal = false;

    /** Les modèles de zones « Vitesses Critiques » et « VMA » ont été ajoutés (une seule fois). */
    @Column(name = "zone_models_seeded", nullable = false)
    private boolean zoneModelsSeeded = false;

    @Column(name = "trial_expires_at")
    private java.time.Instant trialExpiresAt;

    /**
     * Offre du club côté plateforme (essai, pilote, gratuit, payant), fixée par l'équipe depuis le
     * back-office. Rien ne dépend encore d'elle dans l'application : elle prépare le payant et
     * segmente le cockpit.
     */
    @jakarta.persistence.Enumerated(jakarta.persistence.EnumType.STRING)
    @Column(name = "offer", nullable = false, length = 16)
    private com.coachrun.entity.enums.ClubOffer offer = com.coachrun.entity.enums.ClubOffer.FREE;

    /** Fin de l'essai ou de la période pilote ; rien de plus qu'un repère pour relancer. */
    @Column(name = "offer_ends_at")
    private java.time.LocalDate offerEndsAt;

    @Column(name = "offer_note", length = 500)
    private String offerNote;

    public boolean isTrial() {
        return trialExpiresAt != null;
    }

    /**
     * Bornes des domaines d'intensité par défaut, appliquées aux NOUVEAUX athlètes du club.
     * Les athlètes existants gardent les leurs : un réglage de défaut ne réécrit jamais
     * rétroactivement des valeurs déjà personnalisées.
     */
    @Column(name = "default_vc_domain1_pct", precision = 5, scale = 2)
    private java.math.BigDecimal defaultVcDomain1Pct = new java.math.BigDecimal("90.00");

    @Column(name = "default_vc_domain2_pct", precision = 5, scale = 2)
    private java.math.BigDecimal defaultVcDomain2Pct = new java.math.BigDecimal("100.00");

    @Column(name = "default_fc_domain1_pct", precision = 5, scale = 2)
    private java.math.BigDecimal defaultFcDomain1Pct = new java.math.BigDecimal("80.00");

    @Column(name = "default_fc_domain2_pct", precision = 5, scale = 2)
    private java.math.BigDecimal defaultFcDomain2Pct = new java.math.BigDecimal("90.00");
}
