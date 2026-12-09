package com.coachrun.repository;

import com.coachrun.entity.AutoNudge;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface AutoNudgeRepository extends JpaRepository<AutoNudge, UUID> {

    boolean existsByUserIdAndKind(UUID userId, String kind);

    List<AutoNudge> findTop20ByOrderByCreatedAtDesc();

    long countByKind(String kind);
}
