package com.coachrun.repository;

import com.coachrun.entity.AnnouncementReceipt;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AnnouncementReceiptRepository extends JpaRepository<AnnouncementReceipt, UUID> {

    Optional<AnnouncementReceipt> findByAnnouncementIdAndUserId(UUID announcementId, UUID userId);

    List<AnnouncementReceipt> findByUserIdAndAnnouncementIdIn(UUID userId, Collection<UUID> announcementIds);

    /** Vues, clics et fermetures par annonce. */
    @Query("""
            select r.announcementId as announcementId,
                   sum(case when r.seenAt is not null then 1 else 0 end) as seen,
                   sum(case when r.clickedAt is not null then 1 else 0 end) as clicked,
                   sum(case when r.dismissedAt is not null then 1 else 0 end) as dismissed
            from AnnouncementReceipt r
            group by r.announcementId
            """)
    List<Stats> stats();

    interface Stats {
        UUID getAnnouncementId();
        Long getSeen();
        Long getClicked();
        Long getDismissed();
    }
}
