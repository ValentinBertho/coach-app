package com.coachrun.entity;

import com.coachrun.entity.enums.AnnouncementAudience;
import com.coachrun.entity.enums.AnnouncementKind;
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
 * Annonce affichée dans l'application (« Nouveautés »), rédigée depuis le back-office.
 *
 * <p>Pour faire connaître une nouveauté sans e-mail, et savoir qui l'a vue. Visible entre
 * {@code startsAt} et {@code endsAt} (sans fin si nul) tant qu'elle est active ; chaque compte
 * peut la fermer, et ne la revoit plus.</p>
 */
@Getter
@Setter
@Entity
@NoArgsConstructor
@Table(name = "announcements")
public class Announcement extends BaseEntity {

    @Column(name = "title", nullable = false, length = 120)
    private String title;

    @Column(name = "body", length = 1000)
    private String body;

    @Enumerated(EnumType.STRING)
    @Column(name = "audience", nullable = false, length = 16)
    private AnnouncementAudience audience = AnnouncementAudience.ALL;

    @Enumerated(EnumType.STRING)
    @Column(name = "kind", nullable = false, length = 16)
    private AnnouncementKind kind = AnnouncementKind.INFO;

    /** Lien interne (« /app/library/course ») ou externe (https). */
    @Column(name = "link_url", length = 255)
    private String linkUrl;

    @Column(name = "link_label", length = 60)
    private String linkLabel;

    @Column(name = "starts_at", nullable = false)
    private Instant startsAt;

    @Column(name = "ends_at")
    private Instant endsAt;

    @Column(name = "active", nullable = false)
    private boolean active = true;

    @Column(name = "created_by")
    private UUID createdBy;
}
