package com.coachrun.repository;

import com.coachrun.entity.AdminConversation;
import com.coachrun.entity.enums.ConversationStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AdminConversationRepository extends JpaRepository<AdminConversation, UUID> {

    Optional<AdminConversation> findByReplyToken(String replyToken);

    List<AdminConversation> findByEmailIgnoreCaseOrderByLastMessageAtDesc(String email);

    List<AdminConversation> findByUserIdOrderByLastMessageAtDesc(UUID userId);

    List<AdminConversation> findByClubRequestIdOrderByLastMessageAtDesc(UUID clubRequestId);

    @Query("""
            select c from AdminConversation c
            where (:status is null or c.status = :status)
              and (:unread = false or c.unreadCount > 0)
              and (:q = '' or lower(c.email) like lower(concat('%', :q, '%'))
                   or lower(coalesce(c.contactName, '')) like lower(concat('%', :q, '%'))
                   or lower(coalesce(c.subject, '')) like lower(concat('%', :q, '%')))
            order by c.lastMessageAt desc
            """)
    List<AdminConversation> search(@Param("status") ConversationStatus status,
                                   @Param("unread") boolean unread,
                                   @Param("q") String q,
                                   org.springframework.data.domain.Pageable page);

    @Query("select coalesce(sum(c.unreadCount), 0) from AdminConversation c")
    long totalUnread();

    @Query("select count(c) from AdminConversation c where c.unreadCount > 0")
    long conversationsWithUnread();

    @Modifying
    @Query("delete from AdminConversation c where c.lastMessageAt < :cutoff")
    int deleteInactiveBefore(@Param("cutoff") Instant cutoff);
}
