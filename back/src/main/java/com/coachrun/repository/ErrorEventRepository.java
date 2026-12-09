package com.coachrun.repository;

import com.coachrun.entity.ErrorEvent;
import com.coachrun.entity.enums.ErrorEventSource;
import com.coachrun.entity.enums.ErrorEventStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ErrorEventRepository extends JpaRepository<ErrorEvent, UUID> {

    Optional<ErrorEvent> findByFingerprint(String fingerprint);

    /** File filtrable ; les régressions d'abord, puis la plus récente. */
    @Query("""
            select e from ErrorEvent e
            where (:status is null or e.status = :status)
              and (:source is null or e.source = :source)
            order by e.reopened desc, e.lastSeenAt desc
            """)
    Page<ErrorEvent> search(@Param("status") ErrorEventStatus status,
                            @Param("source") ErrorEventSource source,
                            Pageable pageable);

    long countByStatus(ErrorEventStatus status);

    long countByStatusAndLastSeenAtAfter(ErrorEventStatus status, Instant after);

    @Query("select coalesce(sum(e.occurrences), 0) from ErrorEvent e where e.lastSeenAt > :after")
    long sumOccurrencesSeenAfter(@Param("after") Instant after);

    /** Erreurs vues récemment et non ignorées : les candidates à une alerte de pic. */
    List<ErrorEvent> findByStatusNotAndLastSeenAtAfter(ErrorEventStatus status, Instant after);

    /** Purge des erreurs closes qui ne se sont plus reproduites. Les ouvertes restent. */
    @Modifying
    @Query("delete from ErrorEvent e where e.status <> :open and e.lastSeenAt < :before")
    int deleteClosedBefore(@Param("open") ErrorEventStatus open, @Param("before") Instant before);
}
