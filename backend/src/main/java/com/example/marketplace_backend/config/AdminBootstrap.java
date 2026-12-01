package com.example.marketplace_backend.config;

import com.example.marketplace_backend.auth.AuthRequests;
import com.example.marketplace_backend.user.*;
import jakarta.validation.Validator;
import java.util.Locale;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@ConditionalOnProperty(name = "app.admin-bootstrap.enabled", havingValue = "true")
public class AdminBootstrap implements ApplicationRunner {
    private final UserRepository users;
    private final PasswordEncoder passwords;
    private final Validator validator;
    private final String username;
    private final String email;
    private final String password;

    public AdminBootstrap(UserRepository users, PasswordEncoder passwords, Validator validator,
                          @Value("${app.admin-bootstrap.username}") String username,
                          @Value("${app.admin-bootstrap.email}") String email,
                          @Value("${app.admin-bootstrap.password}") String password) {
        this.users = users;
        this.passwords = passwords;
        this.validator = validator;
        this.username = username;
        this.email = email;
        this.password = password;
    }

    @Override @Transactional
    public void run(ApplicationArguments args) {
        var existing = users.findByUsernameIgnoreCase(username);
        if (existing.isPresent()) {
            if (existing.get().getRole() != User.Role.ADMIN) {
                throw new IllegalStateException("管理员用户名已被普通用户占用；不会自动提升权限");
            }
            return; // Explicit initialization never resets an existing administrator's password.
        }
        var input = new AuthRequests.Register(username, email, password, "平台管理员");
        if (!validator.validate(input).isEmpty()) {
            throw new IllegalStateException("管理员初始化配置不完整或格式不合法，请检查环境变量");
        }
        if (users.existsByEmailIgnoreCase(email)) {
            throw new IllegalStateException("管理员邮箱已被使用");
        }
        users.saveAndFlush(new User(username.toLowerCase(Locale.ROOT), email.toLowerCase(Locale.ROOT),
                passwords.encode(password), "平台管理员", User.Role.ADMIN));
    }
}
