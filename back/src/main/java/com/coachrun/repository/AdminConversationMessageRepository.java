package com.coachrun.repository;

import com.coachrun.entity.AdminConversationMessage;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface AdminConversationMessageRepository extends JpaRepository<AdminConversationMessage, UUID> {

    List<AdminConversationMessage> findByConversationIdOrderByCreatedAtAsc(UUID conversationId);

    boolean existsByProviderId(String providerId);

    @Modifying
    @Query("""
            delete from AdminConversationMessage m where m.conversationId in
              (select c.id from AdminConversation c where c.lastMessageAt < :cutoff)
            """)
    int deleteOfInactiveBefore(@Param("cutoff") Instant cutoff);
}
