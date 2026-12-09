package com.coachrun.repository;

import com.coachrun.entity.AdminNote;
import com.coachrun.entity.enums.CrmTargetType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.UUID;

public interface AdminNoteRepository extends JpaRepository<AdminNote, UUID> {

    List<AdminNote> findByTargetTypeAndTargetIdOrderByCreatedAtDesc(CrmTargetType type, UUID targetId);

    @Modifying
    @Query("delete from AdminNote n where n.targetType = com.coachrun.entity.enums.CrmTargetType.USER and not exists (select 1 from User u where u.id = n.targetId)")
    int deleteOrphanUserNotes();

    @Modifying
    @Query("delete from AdminNote n where n.targetType = com.coachrun.entity.enums.CrmTargetType.CLUB and not exists (select 1 from Club c where c.id = n.targetId)")
    int deleteOrphanClubNotes();
}
