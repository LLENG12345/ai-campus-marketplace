package com.example.marketplace_backend.user;

import jakarta.validation.constraints.*;

public final class UserRequests {
    private UserRequests() {}

    public record Profile(
            @Size(min = 1, max = 40) @Pattern(regexp = "(?s).*\\S.*", message = "昵称不能为空白") String nickname,
            @Size(max = 100) String school,
            @Size(max = 100) String contact) {}

    public record Password(
            @NotBlank @Size(max = 72) String oldPassword,
            @NotBlank @Size(min = 8, max = 72)
            @Pattern(regexp = "[\\x21-\\x7E]+", message = "密码须为 8～72 位非空格 ASCII 字符") String newPassword) {}
}
