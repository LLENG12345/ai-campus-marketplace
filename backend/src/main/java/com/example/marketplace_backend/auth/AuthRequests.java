package com.example.marketplace_backend.auth;

import jakarta.validation.constraints.*;

public final class AuthRequests {
    private AuthRequests() {}

    public record Register(
            @NotBlank @Pattern(regexp = "[A-Za-z0-9_]{3,32}", message = "用户名须为 3～32 位字母、数字或下划线") String username,
            @NotBlank @Email @Size(max = 254) String email,
            @NotBlank @Size(min = 8, max = 72)
            @Pattern(regexp = "[\\x21-\\x7E]+", message = "密码须为 8～72 位非空格 ASCII 字符") String password,
            @NotBlank @Size(max = 40) String nickname) {}

    public record Login(@NotBlank @Size(max = 32) String username,
                        @NotBlank @Size(max = 72) String password) {}
}
