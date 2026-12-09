package com.coachrun.dto.response;

import com.coachrun.entity.Announcement;
import com.coachrun.entity.enums.AnnouncementAudience;

import java.time.Instant;
import java.util.UUID;

/**
 * Annonce vue du back-office, avec sa portée.
 *
 * @param live      affichée en ce moment (active, commencée, pas finie)
 * @param seen      comptes qui l'ont vue
 * @param clicked   comptes qui ont suivi son lien
 * @param dismissed comptes qui l'ont fermée
 */
public record AdminAnnouncementResponse(UUID id, String title, String body, AnnouncementAudience audience,
                                        String linkUrl, String linkLabel, Instant startsAt, Instant endsAt,
                                        boolean active, boolean live, Instant createdAt,
                                        long seen, long clicked, long dismissed) {

    public static AdminAnnouncementResponse from(Announcement a, Instant now, long seen, long clicked,
                                                 long dismissed) {
        boolean live = a.isActive() && !a.getStartsAt().isAfter(now)
                && (a.getEndsAt() == null || a.getEndsAt().isAfter(now));
        return new AdminAnnouncementResponse(a.getId(), a.getTitle(), a.getBody(), a.getAudience(),
                a.getLinkUrl(), a.getLinkLabel(), a.getStartsAt(), a.getEndsAt(), a.isActive(), live,
                a.getCreatedAt(), seen, clicked, dismissed);
    }
}
