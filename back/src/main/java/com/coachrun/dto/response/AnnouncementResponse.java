package com.coachrun.dto.response;

import com.coachrun.entity.Announcement;
import com.coachrun.entity.enums.AnnouncementKind;

import java.util.UUID;

/** Annonce telle que l'app l'affiche à un utilisateur. */
public record AnnouncementResponse(UUID id, String title, String body, String linkUrl, String linkLabel,
                                   AnnouncementKind kind) {

    public static AnnouncementResponse from(Announcement a) {
        return new AnnouncementResponse(a.getId(), a.getTitle(), a.getBody(), a.getLinkUrl(), a.getLinkLabel(), a.getKind());
    }
}
