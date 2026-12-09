package com.coachrun.repository;

import com.coachrun.entity.AdminReminder;
import com.coachrun.entity.enums.CrmTargetType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public interface AdminReminderRepository extends JpaRepository<AdminReminder, UUID> {

    List<AdminReminder> findByTargetTypeAndTargetIdOrderByDoneAtAscDueOnAsc(CrmTargetType type, UUID targetId);

    List<AdminReminder> findByDoneAtIsNullOrderByDueOnAsc();

    long countByDoneAtIsNullAndDueOnLessThanEqual(LocalDate day);

    @Modifying
    @Query("delete from AdminReminder r where r.targetType = com.coachrun.entity.enums.CrmTargetType.USER and not exists (select 1 from User u where u.id = r.targetId)")
    int deleteOrphanUserReminders();

    @Modifying
    @Query("delete from AdminReminder r where r.targetType = com.coachrun.entity.enums.CrmTargetType.CLUB and not exists (select 1 from Club c where c.id = r.targetId)")
    int deleteOrphanClubReminders();
}
