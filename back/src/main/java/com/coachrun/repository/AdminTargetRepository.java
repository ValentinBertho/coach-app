package com.coachrun.repository;

import com.coachrun.entity.AdminTarget;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface AdminTargetRepository extends JpaRepository<AdminTarget, UUID> {

    Optional<AdminTarget> findByMetric(String metric);
}
