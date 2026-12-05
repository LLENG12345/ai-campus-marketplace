package com.example.marketplace_backend.admin;

import com.example.marketplace_backend.auth.CurrentUser;
import com.example.marketplace_backend.common.*;
import com.example.marketplace_backend.user.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AdminUserService {
    private final UserRepository users;
    private final AdminLogService logs;
    private final CurrentUser current;

    public AdminUserService(UserRepository users, AdminLogService logs, CurrentUser current) {
        this.users = users;
        this.logs = logs;
        this.current = current;
    }

    @Transactional(readOnly = true)
    public PageResponse<AdminUserView> list(String keyword, int page, int size) {
        String raw = keyword == null ? "" : keyword;
        if (raw.length() > 100) throw new BusinessException(HttpStatus.BAD_REQUEST, "搜索词不能超过 100 字符");
        var pageable = PageResponse.request(page, size);
        String trimmed = raw.strip();
        if (trimmed.isEmpty()) {
            return PageResponse.from(users.findAll(pageable).map(AdminUserView::from));
        }
        String term = "%" + trimmed.replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
        return PageResponse.from(users.search(term, pageable).map(AdminUserView::from));
    }

    @Transactional
    public void changeStatus(Long id, boolean enabled, String reason) {
        Long adminId = current.id();
        // Acquire admin (referenced by admin_operation_logs.admin_id FK S-lock) and target user
        // in ascending ID order so status updates never invert users locks against pair writes.
        User user;
        if (adminId.equals(id)) {
            user = users.findForUpdate(id)
                    .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "用户不存在"));
        } else if (adminId < id) {
            users.findForShare(adminId)
                    .orElseThrow(() -> new BusinessException(HttpStatus.UNAUTHORIZED, "登录状态已失效"));
            user = users.findForUpdate(id)
                    .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "用户不存在"));
        } else {
            user = users.findForUpdate(id)
                    .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "用户不存在"));
            users.findForShare(adminId)
                    .orElseThrow(() -> new BusinessException(HttpStatus.UNAUTHORIZED, "登录状态已失效"));
        }
        if (user.getRole() == User.Role.ADMIN) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "不能通过用户管理接口修改管理员状态");
        }
        if (user.isEnabled() == enabled) {
            throw new BusinessException(HttpStatus.CONFLICT, "用户已经处于该状态，请刷新列表");
        }
        user.changeStatus(enabled);
        logs.record(enabled ? "ENABLE_USER" : "DISABLE_USER", "USER", id, reason);
    }

    public record AdminUserView(Long id, String username, String email, String nickname,
                                String school, User.Role role, boolean enabled) {
        static AdminUserView from(User user) {
            return new AdminUserView(user.getId(), user.getUsername(), user.getEmail(), user.getNickname(),
                    user.getSchool(), user.getRole(), user.isEnabled());
        }
    }
}
