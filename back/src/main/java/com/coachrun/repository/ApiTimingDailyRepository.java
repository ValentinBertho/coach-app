package com.coachrun.repository;

import com.coachrun.entity.ApiTimingDaily;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ApiTimingDailyRepository extends JpaRepository<ApiTimingDaily, UUID> {

    Optional<ApiTimingDaily> findByTimingDayAndAppVersionAndMethodAndRoute(
            LocalDate timingDay, String appVersion, String method, String route);

    List<ApiTimingDaily> findByTimingDayGreaterThanEqual(LocalDate since);

    @Modifying
    @Query("delete from ApiTimingDaily t where t.timingDay < :before")
    int deleteByTimingDayBefore(@Param("before") LocalDate before);
}
