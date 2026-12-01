package com.example.marketplace_backend.admin;

import com.example.marketplace_backend.common.*;
import com.example.marketplace_backend.user.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AdminUserService {
    private final UserRepository users;
    private final AdminLogService logs;

    public AdminUserService(UserRepository users, AdminLogService logs) {
        this.users = users;
        this.logs = logs;
    }

    @Transactional(readOnly = true)
    public PageResponse<AdminUserView> list(String keyword, int page, int size) {
        if (keyword.length() > 100) throw new BusinessException(HttpStatus.BAD_REQUEST, "搜索词不能超过 100 字符");
        String term = "%" + keyword.trim().replace("!", "!!").replace("%", "!%")
                .replace("_", "!_") + "%";
        return PageResponse.from(users.search(term, PageResponse.request(page, size)).map(AdminUserView::from));
    }

    @Transactional
    public void changeStatus(Long id, boolean enabled, String reason) {
        User user = users.findForUpdate(id)
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "用户不存在"));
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
