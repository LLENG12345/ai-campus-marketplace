package com.example.marketplace_backend.notification;

import java.time.Instant;
import jakarta.persistence.*;

@Entity
@Table(name = "notifications")
public class Notification {
    public enum Type { TRADE_APPLIED, TRADE_ACCEPTED, TRADE_REJECTED, TRADE_CANCELLED, TRADE_COMPLETED, SYSTEM }

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    Long id;
    @Column(nullable = false, updatable = false)
    Long userId;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 24)
    Type type;
    @Column(nullable = false, length = 120)
    String title;
    @Column(nullable = false, length = 500)
    String content;
    @Column(length = 20)
    String refType;
    Long refId;
    Instant readAt;
    @Column(nullable = false, updatable = false)
    Instant createdAt;

    protected Notification() {}

    public Notification(Long userId, Type type, String title, String content, String refType, Long refId) {
        this.userId = userId;
        this.type = type;
        this.title = truncate(title, 120);
        this.content = truncate(content, 500);
        this.refType = refType;
        this.refId = refId;
    }

    void markRead() {
        if (readAt == null) readAt = Instant.now();
    }

    @PrePersist void create() { createdAt = Instant.now(); }

    private static String truncate(String value, int max) {
        if (value == null) return "";
        return value.length() <= max ? value : value.substring(0, max);
    }
}
