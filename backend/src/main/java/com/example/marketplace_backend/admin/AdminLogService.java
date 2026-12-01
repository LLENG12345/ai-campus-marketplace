package com.example.marketplace_backend.admin;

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

    // Call inside the business transaction so the action and its audit record commit together.
    @Transactional(propagation = Propagation.MANDATORY)
    public void record(String action, String targetType, Long targetId, String reason) {
        User admin = currentUser.get();
        if (admin.getRole() != User.Role.ADMIN) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "仅管理员可写入管理日志");
        }
        if (action == null || action.isBlank() || action.length() > 40
                || targetType == null || targetType.isBlank() || targetType.length() > 40
                || targetId == null || targetId < 1 || reason == null || reason.isBlank() || reason.length() > 255) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "管理日志参数不合法");
        }
        logs.save(new AdminOperationLog(admin.getId(), action, targetType, targetId, reason.trim()));
    }

    @Transactional(readOnly = true)
    public PageResponse<AdminOperationLog> list(int page, int size) {
        return PageResponse.from(logs.findAll(PageResponse.request(page, size)));
    }
}
