package com.example.marketplace_backend.admin;

import java.time.Instant;
import com.example.marketplace_backend.auth.CurrentUser;
import com.example.marketplace_backend.common.*;
import com.example.marketplace_backend.user.User;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
public class AdminLogService {
    private final AdminOperationLogRepository logs;
    private final CurrentUser currentUser;

    public AdminLogService(AdminOperationLogRepository logs, CurrentUser currentUser) {
        this.logs = logs;
        this.currentUser = currentUser;
    }

    public record AdminLogView(Long id, Long adminId, String action, String targetType,
                               Long targetId, String reason, Instant createdAt) {
        static AdminLogView from(AdminOperationLog log) {
            return new AdminLogView(log.getId(), log.getAdminId(), log.getAction(),
                    log.getTargetType(), log.getTargetId(), log.getReason(), log.getCreatedAt());
        }
    }

    // Call inside the business transaction so the action and its audit record commit together.
    @Transactional(propagation = Propagation.MANDATORY)
    public void record(String action, String targetType, Long targetId, String reason) {
        User admin = currentUser.get();
        if (admin.getRole() != User.Role.ADMIN) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "仅管理员可写入管理日志");
        }
        String normalizedReason = reason == null ? "" : reason.strip();
        if (action == null || action.isBlank() || action.length() > 40
                || targetType == null || targetType.isBlank() || targetType.length() > 40
                || targetId == null || targetId < 1 || normalizedReason.isEmpty() || normalizedReason.length() > 255) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "管理日志参数不合法");
        }
        logs.save(new AdminOperationLog(admin.getId(), action, targetType, targetId, normalizedReason));
    }

    @Transactional(readOnly = true)
    public PageResponse<AdminLogView> list(int page, int size) {
        return PageResponse.from(logs.findAll(PageResponse.request(page, size)).map(AdminLogView::from));
    }
}
