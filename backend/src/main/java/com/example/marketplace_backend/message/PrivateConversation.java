package com.example.marketplace_backend.message;

import java.time.Instant;
import jakarta.persistence.*;

@Entity
@Table(name = "private_conversations", uniqueConstraints =
        @UniqueConstraint(columnNames = {"low_user_id", "high_user_id"}))
public class PrivateConversation {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    Long id;
    @Column(nullable = false) Long lowUserId;
    @Column(nullable = false) Long highUserId;
    @Column(nullable = false) long lowReadId;
    @Column(nullable = false) long highReadId;
    Long lastMessageId;
    @Column(nullable = false, updatable = false) Instant createdAt;

    protected PrivateConversation() {}

    PrivateConversation(Long first, Long second) {
        lowUserId = Math.min(first, second);
        highUserId = Math.max(first, second);
    }

    @PrePersist void create() { createdAt = Instant.now(); }
    boolean includes(Long user) { return lowUserId.equals(user) || highUserId.equals(user); }
    Long peer(Long user) { return lowUserId.equals(user) ? highUserId : lowUserId; }
    long readId(Long user) { return lowUserId.equals(user) ? lowReadId : highReadId; }
    void markRead(Long user, long throughId) {
        if (lowUserId.equals(user)) lowReadId = Math.max(lowReadId, throughId);
        else highReadId = Math.max(highReadId, throughId);
    }
}
