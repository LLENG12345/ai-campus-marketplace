package com.example.marketplace_backend.message;

import java.util.*;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

public interface PrivateMessageRepository extends JpaRepository<PrivateMessage, Long> {
    Optional<PrivateMessage> findByConversationIdAndClientId(Long conversationId, String clientId);
    List<PrivateMessage> findByConversationIdOrderByIdDesc(Long conversationId, Pageable pageable);
    List<PrivateMessage> findByConversationIdAndIdLessThanOrderByIdDesc(Long conversationId, Long id, Pageable pageable);
    List<PrivateMessage> findByConversationIdAndIdGreaterThanOrderByIdAsc(Long conversationId, Long id, Pageable pageable);
    long countByConversationIdAndSenderIdNotAndIdGreaterThan(Long conversationId, Long senderId, Long readId);

    @Query("select count(m) from PrivateMessage m, PrivateConversation c "
            + "where m.conversationId=c.id and m.senderId<>:me "
            + "and ((c.lowUserId=:me and m.id>c.lowReadId) or (c.highUserId=:me and m.id>c.highReadId))")
    long unreadTotal(@Param("me") Long me);
}
