package com.coachrun.repository;

import com.coachrun.entity.FunnelCounter;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

public interface FunnelCounterRepository extends JpaRepository<FunnelCounter, UUID> {

    Optional<FunnelCounter> findByDayAndKind(LocalDate day, String kind);

    @Query("select coalesce(sum(c.value), 0) from FunnelCounter c where c.kind = :kind and c.day >= :from")
    long sumSince(@Param("kind") String kind, @Param("from") LocalDate from);
}
