package com.example.marketplace_backend.auth;

import com.example.marketplace_backend.common.BusinessException;
import com.example.marketplace_backend.user.User;
import com.example.marketplace_backend.user.UserRepository;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

@Component
public class CurrentUser {
    private final UserRepository users;

    public CurrentUser(UserRepository users) { this.users = users; }

    public Long id() {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !(authentication.getPrincipal() instanceof PlatformUser principal)) {
            throw new BusinessException(HttpStatus.UNAUTHORIZED, "请先登录");
        }
        return principal.getId();
    }

    public User get() {
        return users.findById(id())
                .orElseThrow(() -> new BusinessException(HttpStatus.UNAUTHORIZED, "登录状态已失效"));
    }
}
