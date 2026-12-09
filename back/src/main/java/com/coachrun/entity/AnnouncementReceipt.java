package com.coachrun.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

/** Ce qu'un compte a fait d'une annonce : vue, lien ouvert, fermée. */
@Getter
@Setter
@Entity
@NoArgsConstructor
@Table(name = "announcement_receipts",
        uniqueConstraints = @UniqueConstraint(name = "uq_announcement_receipt",
                columnNames = {"announcement_id", "user_id"}))
public class AnnouncementReceipt extends BaseEntity {

    @Column(name = "announcement_id", nullable = false)
    private UUID announcementId;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "seen_at")
    private Instant seenAt;

    @Column(name = "clicked_at")
    private Instant clickedAt;

    @Column(name = "dismissed_at")
    private Instant dismissedAt;
}
