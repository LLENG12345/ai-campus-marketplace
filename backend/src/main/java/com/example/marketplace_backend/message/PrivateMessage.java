package com.example.marketplace_backend.message;

import java.time.Instant;
import jakarta.persistence.*;

@Entity
@Table(name = "private_messages", uniqueConstraints =
        @UniqueConstraint(columnNames = {"conversation_id", "sender_id", "client_id"}))
public class PrivateMessage {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) Long id;
    @Column(nullable = false) Long conversationId;
    @Column(nullable = false) Long senderId;
    @Column(nullable = false, length = 2000) String content;
    @Column(nullable = false, length = 64) String clientId;
    @Column(nullable = false, updatable = false) Instant createdAt;

    protected PrivateMessage() {}

    PrivateMessage(Long conversationId, Long senderId, String content, String clientId) {
        this.conversationId = conversationId;
        this.senderId = senderId;
        this.content = content;
        this.clientId = clientId;
    }

    @PrePersist void create() { createdAt = Instant.now(); }
}
