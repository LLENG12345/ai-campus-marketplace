package com.example.marketplace_backend.config;

import java.io.IOException;
import java.util.Optional;
import java.util.regex.Pattern;
import com.example.marketplace_backend.auth.PlatformUser;
import com.example.marketplace_backend.user.User;
import com.example.marketplace_backend.user.UserRepository;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.logout.CookieClearingLogoutHandler;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.dao.DataAccessException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class SessionValidityFilter extends OncePerRequestFilter {
    private static final Logger log = LoggerFactory.getLogger(SessionValidityFilter.class);
    private static final Pattern PUBLIC_ITEM_PATH = Pattern.compile("^/api/(products|files)/[0-9]+$");
    private final UserRepository users;
    private final SecurityJson json;

    public SessionValidityFilter(UserRepository users, SecurityJson json) {
        this.users = users;
        this.json = json;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                     FilterChain chain) throws ServletException, IOException {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof PlatformUser principal) {
            Optional<User> user;
            try {
                user = users.findById(principal.getId());
            } catch (DataAccessException ex) {
                log.error("Unable to validate session", ex);
                json.write(response, 500, "服务器内部错误");
                return;
            }
            if (user.isEmpty() || !user.get().isEnabled()
                    || user.get().getSessionVersion() != principal.getSessionVersion()
                    || user.get().getRole() != principal.getRole()) {
                new SecurityContextLogoutHandler().logout(request, response, authentication);
                new CookieClearingLogoutHandler("JSESSIONID").logout(request, response, authentication);
                if (isPublicRead(request)) {
                    chain.doFilter(request, response);
                    return;
                }
                json.write(response, 401, "登录状态已失效，请重新登录");
                return;
            }
        }
        chain.doFilter(request, response);
    }

    private boolean isPublicRead(HttpServletRequest request) {
        if (!"GET".equalsIgnoreCase(request.getMethod())) return false;
        String path = request.getRequestURI();
        return "/api/auth/csrf".equals(path)
                || "/api/categories".equals(path)
                || "/api/products".equals(path)
                || PUBLIC_ITEM_PATH.matcher(path).matches();
    }
}
