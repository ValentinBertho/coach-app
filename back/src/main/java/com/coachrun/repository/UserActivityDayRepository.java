package com.coachrun.repository;

import com.coachrun.entity.UserActivityDay;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public interface UserActivityDayRepository extends JpaRepository<UserActivityDay, UUID> {

    boolean existsByUserIdAndActivityDay(UUID userId, LocalDate activityDay);

    /** (compte, jour) sur une période, pour les cohortes. */
    @Query("select d.userId as userId, d.activityDay as day from UserActivityDay d where d.activityDay >= :since")
    List<UserDay> findSince(@Param("since") LocalDate since);

    @Query("select count(distinct d.userId) from UserActivityDay d where d.activityDay >= :since")
    long countActiveUsersSince(@Param("since") LocalDate since);

    @Query("select count(distinct d.userId) from UserActivityDay d"
            + " where d.activityDay >= :from and d.activityDay < :to")
    long countActiveUsersBetween(@Param("from") LocalDate from, @Param("to") LocalDate to);

    @Modifying
    @Query("delete from UserActivityDay d where d.activityDay < :before")
    int deleteByActivityDayBefore(@Param("before") LocalDate before);

    interface UserDay {
        UUID getUserId();
        LocalDate getDay();
    }
}
