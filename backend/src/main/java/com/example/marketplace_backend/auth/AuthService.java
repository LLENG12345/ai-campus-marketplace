package com.example.marketplace_backend.auth;

import java.util.Locale;
import com.example.marketplace_backend.common.BusinessException;
import com.example.marketplace_backend.user.*;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthService {
    private final UserRepository users;
    private final PasswordEncoder passwords;

    public AuthService(UserRepository users, PasswordEncoder passwords) {
        this.users = users;
        this.passwords = passwords;
    }

    @Transactional
    public UserView register(AuthRequests.Register request) {
        String username = request.username().toLowerCase(Locale.ROOT);
        String email = request.email().strip().toLowerCase(Locale.ROOT);
        String nickname = request.nickname().strip();
        if (nickname.isEmpty()) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "昵称不能为空");
        }
        if (users.existsByUsernameIgnoreCase(username)) {
            throw new BusinessException(HttpStatus.CONFLICT, "用户名已被使用");
        }
        if (users.existsByEmailIgnoreCase(email)) {
            throw new BusinessException(HttpStatus.CONFLICT, "邮箱已被使用");
        }
        User user = new User(username, email, passwords.encode(request.password()),
                nickname, User.Role.USER);
        return UserView.from(users.saveAndFlush(user));
    }
}
