package com.coachrun.repository;

import com.coachrun.entity.Announcement;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface AnnouncementRepository extends JpaRepository<Announcement, UUID> {

    List<Announcement> findAllByOrderByStartsAtDesc();

    /** Annonces en cours : actives, commencées, pas encore terminées. */
    @Query("""
            select a from Announcement a
            where a.active = true and a.startsAt <= :now and (a.endsAt is null or a.endsAt > :now)
            order by a.startsAt desc
            """)
    List<Announcement> findLive(@Param("now") Instant now);
}
