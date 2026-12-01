package com.example.marketplace_backend.admin;

import java.time.Instant;
import jakarta.persistence.*;

@Entity
@Table(name = "admin_operation_logs")
public class AdminOperationLog {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false)
    private Long adminId;
    @Column(nullable = false, length = 40)
    private String action;
    @Column(nullable = false, length = 40)
    private String targetType;
    @Column(nullable = false)
    private Long targetId;
    @Column(nullable = false, length = 255)
    private String reason;
    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    protected AdminOperationLog() {}

    public AdminOperationLog(Long adminId, String action, String targetType, Long targetId, String reason) {
        this.adminId = adminId;
        this.action = action;
        this.targetType = targetType;
        this.targetId = targetId;
        this.reason = reason;
        this.createdAt = Instant.now();
    }

    public Long getId() { return id; }
    public Long getAdminId() { return adminId; }
    public String getAction() { return action; }
    public String getTargetType() { return targetType; }
    public Long getTargetId() { return targetId; }
    public String getReason() { return reason; }
    public Instant getCreatedAt() { return createdAt; }
}
