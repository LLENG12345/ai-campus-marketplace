package com.example.marketplace_backend.user;

import java.time.Instant;

// Only this DTO, never the entity or authentication principal, is returned to clients.
public record UserView(Long id, String username, String email, String nickname, String school,
                       String contact, User.Role role, boolean enabled, Instant createdAt, Instant updatedAt,
                       Long avatarFileId, String avatarUrl) {
    public static UserView from(User user) {
        return new UserView(user.getId(), user.getUsername(), user.getEmail(), user.getNickname(),
                user.getSchool(), user.getContact(), user.getRole(), user.isEnabled(),
                user.getCreatedAt(), user.getUpdatedAt(),user.getAvatarFileId(),
                user.getAvatarFileId()==null?null:"/api/files/"+user.getAvatarFileId());
    }
}
