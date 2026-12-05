package com.example.marketplace_backend.message;

import java.util.Optional;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.*;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

public interface PrivateConversationRepository extends JpaRepository<PrivateConversation, Long> {
    // Scalar discovery avoids putting a stale conversation entity in the persistence context.
    @Query("select case when c.lowUserId=:me then c.highUserId else c.lowUserId end "
            + "from PrivateConversation c where c.id=:id and (c.lowUserId=:me or c.highUserId=:me)")
    Optional<Long> peerId(@Param("id") Long id, @Param("me") Long me);

    // Return only the ID so the locking read by primary key loads current conversation fields.
    @Query("select c.id from PrivateConversation c where c.lowUserId=:low and c.highUserId=:high")
    Optional<Long> findPairId(@Param("low") Long low, @Param("high") Long high);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from PrivateConversation c where c.id=:id")
    Optional<PrivateConversation> lock(@Param("id") Long id);

    @Query("select c from PrivateConversation c where (c.lowUserId=:me or c.highUserId=:me) "
            + "and c.lastMessageId is not null")
    Page<PrivateConversation> inbox(@Param("me") Long me, Pageable pageable);
}
