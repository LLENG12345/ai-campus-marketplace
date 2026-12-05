package com.example.marketplace_backend.user;

import java.time.Instant;
import jakarta.persistence.*;

@Entity
@Table(name = "users")
public class User {
    public enum Role { USER, ADMIN }

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false, unique = true, length = 32)
    private String username;
    @Column(nullable = false, unique = true, length = 254)
    private String email;
    @Column(name = "password_hash", nullable = false, length = 100)
    private String passwordHash;
    @Column(nullable = false, length = 40)
    private String nickname;
    @Column(nullable = false, length = 100)
    private String school = "";
    @Column(nullable = false, length = 100)
    private String contact = "";
    private Long avatarFileId;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 16)
    private Role role = Role.USER;
    @Column(nullable = false)
    private boolean enabled = true;
    @Column(nullable = false)
    private long sessionVersion;
    @Column(nullable = false, updatable = false)
    private Instant createdAt;
    @Column(nullable = false)
    private Instant updatedAt;

    protected User() {}

    public User(String username, String email, String passwordHash, String nickname, Role role) {
        this.username = username;
        this.email = email;
        this.passwordHash = passwordHash;
        this.nickname = nickname;
        this.role = role;
    }

    @PrePersist void create() { createdAt = updatedAt = Instant.now(); }
    @PreUpdate void update() { updatedAt = Instant.now(); }

    public void updateProfile(String nickname, String school, String contact) {
        if (nickname != null) this.nickname = nickname.strip();
        if (school != null) this.school = school.strip();
        if (contact != null) this.contact = contact.strip();
    }

    public void changePassword(String passwordHash) {
        this.passwordHash = passwordHash;
        sessionVersion++;
    }

    public void changeStatus(boolean enabled) {
        this.enabled = enabled;
        if (!enabled) sessionVersion++;
    }

    public Long getId() { return id; }
    public String getUsername() { return username; }
    public String getEmail() { return email; }
    public String getPasswordHash() { return passwordHash; }
    public String getNickname() { return nickname; }
    public String getSchool() { return school; }
    public String getContact() { return contact; }
    public Long getAvatarFileId() { return avatarFileId; }
    public void setAvatarFileId(Long id) { avatarFileId = id; }
    public Role getRole() { return role; }
    public boolean isEnabled() { return enabled; }
    public long getSessionVersion() { return sessionVersion; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
