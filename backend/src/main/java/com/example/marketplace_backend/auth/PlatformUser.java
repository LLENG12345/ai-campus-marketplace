package com.example.marketplace_backend.auth;

import com.example.marketplace_backend.user.User;
import org.springframework.security.core.authority.AuthorityUtils;

public class PlatformUser extends org.springframework.security.core.userdetails.User {
    private final Long id;
    private final long sessionVersion;
    private final User.Role role;

    public PlatformUser(User user) {
        super(user.getUsername(), user.getPasswordHash(), user.isEnabled(), true, true, true,
                AuthorityUtils.createAuthorityList("ROLE_" + user.getRole().name()));
        id = user.getId();
        sessionVersion = user.getSessionVersion();
        role = user.getRole();
    }

    public Long getId() { return id; }
    public long getSessionVersion() { return sessionVersion; }
    public User.Role getRole() { return role; }
}
