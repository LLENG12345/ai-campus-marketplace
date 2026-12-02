package com.example.marketplace_backend.message;

import java.util.Optional;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.*;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

public interface PrivateConversationRepository extends JpaRepository<PrivateConversation, Long> {
    // Current read is required after waiting for the user lock under MySQL REPEATABLE READ.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<PrivateConversation> findByLowUserIdAndHighUserId(Long low, Long high);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from PrivateConversation c where c.id=:id")
    Optional<PrivateConversation> lock(@Param("id") Long id);

    @Query("select c from PrivateConversation c where (c.lowUserId=:me or c.highUserId=:me) "
            + "and c.lastMessageId is not null")
    Page<PrivateConversation> inbox(@Param("me") Long me, Pageable pageable);
}
