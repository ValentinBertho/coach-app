package com.coachrun.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.UUID;

/** Une note de 0 à 10 donnée dans un bandeau NPS, avec le commentaire facultatif qui l'accompagne. */
@Getter
@Setter
@Entity
@NoArgsConstructor
@Table(name = "nps_responses")
public class NpsResponse extends BaseEntity {

    @Column(name = "announcement_id", nullable = false)
    private UUID announcementId;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    /** Rôle au moment de la réponse, pour lire le score des coachs à part de celui des athlètes. */
    @Column(name = "role", length = 20)
    private String role;

    @Column(name = "score", nullable = false)
    private int score;

    @Column(name = "comment", length = 2000)
    private String comment;
}
