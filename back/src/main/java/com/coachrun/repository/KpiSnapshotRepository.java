package com.coachrun.repository;

import com.coachrun.entity.KpiSnapshot;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface KpiSnapshotRepository extends JpaRepository<KpiSnapshot, UUID> {

    Optional<KpiSnapshot> findByWeekStartAndMetric(LocalDate weekStart, String metric);

    List<KpiSnapshot> findByWeekStartGreaterThanEqualOrderByWeekStartAsc(LocalDate from);
}
