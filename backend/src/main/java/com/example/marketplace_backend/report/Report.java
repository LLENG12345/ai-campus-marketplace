package com.example.marketplace_backend.report;

import java.time.Instant;
import jakarta.persistence.*;

@Entity
@Table(name = "reports")
public class Report {
    public enum Status { PENDING, RESOLVED_BLOCKED, DISMISSED }

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    Long id;
    @Column(nullable = false, updatable = false)
    Long productId;
    @Column(nullable = false, updatable = false)
    Long reporterId;
    @Column(nullable = false, length = 500)
    String reason;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 24)
    Status status = Status.PENDING;
    Long handledBy;
    @Column(length = 255)
    String adminNote;
    Instant handledAt;
    @Column(nullable = false, updatable = false)
    Instant createdAt;

    protected Report() {}

    Report(Long productId, Long reporterId, String reason) {
        this.productId = productId;
        this.reporterId = reporterId;
        this.reason = reason;
    }

    void resolve(Long adminId, Status next, String note) {
        this.status = next;
        this.handledBy = adminId;
        this.adminNote = note;
        this.handledAt = Instant.now();
    }

    @PrePersist void create() { createdAt = Instant.now(); }
}
