package com.coachrun.repository;

import com.coachrun.entity.AdminTag;
import com.coachrun.entity.enums.CrmTargetType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AdminTagRepository extends JpaRepository<AdminTag, UUID> {

    List<AdminTag> findByTargetTypeAndTargetIdOrderByTagAsc(CrmTargetType type, UUID targetId);

    List<AdminTag> findByTargetTypeAndTargetIdIn(CrmTargetType type, Collection<UUID> targetIds);

    Optional<AdminTag> findByTargetTypeAndTargetIdAndTag(CrmTargetType type, UUID targetId, String tag);

    List<AdminTag> findByTagOrderByCreatedAtDesc(String tag);

    @Query("select t.tag, count(t) from AdminTag t group by t.tag order by count(t) desc, t.tag")
    List<Object[]> countByTag();

    @Modifying
    @Query("delete from AdminTag t where t.targetType = com.coachrun.entity.enums.CrmTargetType.USER and not exists (select 1 from User u where u.id = t.targetId)")
    int deleteOrphanUserTags();

    @Modifying
    @Query("delete from AdminTag t where t.targetType = com.coachrun.entity.enums.CrmTargetType.CLUB and not exists (select 1 from Club c where c.id = t.targetId)")
    int deleteOrphanClubTags();
}
