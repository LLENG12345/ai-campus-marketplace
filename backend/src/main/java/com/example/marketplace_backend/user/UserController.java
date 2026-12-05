package com.example.marketplace_backend.user;

import com.example.marketplace_backend.auth.CurrentUser;
import com.example.marketplace_backend.common.ApiResponse;
import jakarta.servlet.http.*;
import jakarta.validation.Valid;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.logout.CookieClearingLogoutHandler;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/users/me")
public class UserController {
    private final CurrentUser currentUser;
    private final UserService users;

    public UserController(CurrentUser currentUser, UserService users) {
        this.currentUser = currentUser;
        this.users = users;
    }

    @GetMapping
    public ApiResponse<UserView> me() { return ApiResponse.ok(UserView.from(currentUser.get())); }

    @PatchMapping
    public ApiResponse<UserView> update(@Valid @RequestBody UserRequests.Profile request) {
        return ApiResponse.ok(users.update(currentUser.id(), request));
    }

    @PutMapping("/password")
    public ApiResponse<Void> password(@Valid @RequestBody UserRequests.Password input,
                                      HttpServletRequest request, HttpServletResponse response) {
        users.changePassword(currentUser.id(), input);
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        new SecurityContextLogoutHandler().logout(request, response, authentication);
        new CookieClearingLogoutHandler("JSESSIONID").logout(request, response, authentication);
        return ApiResponse.ok(null);
    }
}
