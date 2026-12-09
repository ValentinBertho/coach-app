package com.coachrun.repository;

import com.coachrun.entity.NpsResponse;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface NpsResponseRepository extends JpaRepository<NpsResponse, UUID> {

    Optional<NpsResponse> findByAnnouncementIdAndUserId(UUID announcementId, UUID userId);

    List<NpsResponse> findByAnnouncementIdOrderByCreatedAtDesc(UUID announcementId);

    List<NpsResponse> findByAnnouncementIdIn(Collection<UUID> announcementIds);
}
