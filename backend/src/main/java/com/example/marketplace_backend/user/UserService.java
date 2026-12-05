package com.example.marketplace_backend.user;

import com.example.marketplace_backend.common.BusinessException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class UserService {
    private final UserRepository users;
    private final PasswordEncoder passwords;

    public UserService(UserRepository users, PasswordEncoder passwords) {
        this.users = users;
        this.passwords = passwords;
    }

    @Transactional
    public UserView update(Long id, UserRequests.Profile request) {
        if (request.nickname() != null && request.nickname().strip().isEmpty()) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "昵称不能为空");
        }
        User user = requireLocked(id);
        user.updateProfile(request.nickname(), request.school(), request.contact());
        users.flush();
        return UserView.from(user);
    }

    @Transactional
    public void changePassword(Long id, UserRequests.Password request) {
        User user = requireLocked(id);
        if (!passwords.matches(request.oldPassword(), user.getPasswordHash())) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "原密码不正确");
        }
        user.changePassword(passwords.encode(request.newPassword()));
    }

    private User requireLocked(Long id) {
        return users.findForUpdate(id)
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "用户不存在"));
    }
}
