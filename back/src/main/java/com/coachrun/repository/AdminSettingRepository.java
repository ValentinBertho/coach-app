package com.coachrun.repository;

import com.coachrun.entity.AdminSetting;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface AdminSettingRepository extends JpaRepository<AdminSetting, UUID> {

    Optional<AdminSetting> findByKey(String key);
}
