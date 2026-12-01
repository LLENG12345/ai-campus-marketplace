package com.example.marketplace_backend.auth;

import com.example.marketplace_backend.common.ApiResponse;
import com.example.marketplace_backend.user.UserView;
import jakarta.servlet.http.*;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.*;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.session.SessionAuthenticationStrategy;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/auth")
public class AuthController {
    private final AuthService auth;
    private final AuthenticationManager authenticationManager;
    private final SecurityContextRepository contexts;
    private final SessionAuthenticationStrategy sessions;
    private final CurrentUser currentUser;

    public AuthController(AuthService auth, AuthenticationManager authenticationManager,
                          SecurityContextRepository contexts, SessionAuthenticationStrategy sessions,
                          CurrentUser currentUser) {
        this.auth = auth;
        this.authenticationManager = authenticationManager;
        this.contexts = contexts;
        this.sessions = sessions;
        this.currentUser = currentUser;
    }

    @GetMapping("/csrf")
    public ApiResponse<CsrfView> csrf(CsrfToken token) {
        return ApiResponse.ok(new CsrfView(token.getHeaderName(), token.getToken()));
    }

    public record CsrfView(String headerName, String token) {}

    @PostMapping("/register") @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<UserView> register(@Valid @RequestBody AuthRequests.Register request) {
        return ApiResponse.ok(auth.register(request));
    }

    @PostMapping("/login")
    public ApiResponse<UserView> login(@Valid @RequestBody AuthRequests.Login input,
                                       HttpServletRequest request, HttpServletResponse response) {
        var authentication = authenticationManager.authenticate(
                UsernamePasswordAuthenticationToken.unauthenticated(input.username().trim(), input.password()));
        sessions.onAuthentication(authentication, request, response);
        var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);
        contexts.saveContext(context, request, response);
        return ApiResponse.ok(UserView.from(currentUser.get()));
    }

    @GetMapping("/me")
    public ApiResponse<UserView> me() { return ApiResponse.ok(UserView.from(currentUser.get())); }
}
