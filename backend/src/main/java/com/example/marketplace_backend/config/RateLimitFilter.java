package com.example.marketplace_backend.config;

import java.io.IOException;
import java.time.Clock;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import com.example.marketplace_backend.auth.PlatformUser;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

public class RateLimitFilter extends OncePerRequestFilter {
    private static final long WINDOW_MILLIS = 60_000L;
    private static final int MAX_BUCKETS = 10_000;

    private final boolean enabled;
    private final SecurityJson json;
    private final Clock clock;
    private final int aiPerMinute;
    private final ConcurrentHashMap<String, ArrayDeque<Long>> buckets = new ConcurrentHashMap<>();

    public RateLimitFilter(boolean enabled, SecurityJson json) {
        this(enabled, json, 10);
    }

    public RateLimitFilter(boolean enabled, SecurityJson json, int aiPerMinute) {
        this(enabled, json, aiPerMinute, Clock.systemUTC());
    }

    RateLimitFilter(boolean enabled, SecurityJson json, int aiPerMinute, Clock clock) {
        this.enabled = enabled;
        this.json = json;
        this.aiPerMinute = Math.max(1, aiPerMinute);
        this.clock = clock;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        if (!enabled) {
            chain.doFilter(request, response);
            return;
        }
        Rule rule = match(request);
        if (rule != null) {
            String key = rule.bucket() + ":" + subject(request, rule.perUser());
            long now = clock.millis();
            if (!tryAcquire(key, rule.limit(), now)) {
                response.setHeader("Retry-After", "60");
                json.write(response, 429, "请求过于频繁，请稍后再试");
                return;
            }
        }
        chain.doFilter(request, response);
    }

    private Rule match(HttpServletRequest request) {
        if (!"POST".equalsIgnoreCase(request.getMethod())) return null;
        String path = request.getRequestURI();
        if ("/api/auth/login".equals(path)) return new Rule("login", 20, false);
        if ("/api/auth/register".equals(path)) return new Rule("register", 10, false);
        if ("/api/files".equals(path)) return new Rule("upload", 30, true);
        if (path.startsWith("/api/private-messages/conversations/") && path.endsWith("/messages")) {
            return new Rule("message", 60, true);
        }
        // 三个 AI 端点共享同一用户桶：单次模型调用有成本，且均会写日志表
        if ("/api/ai/classify".equals(path) || "/api/ai/describe".equals(path) || "/api/ai/risk-check".equals(path)) {
            return new Rule("ai", aiPerMinute, true);
        }
        return null;
    }

    private String subject(HttpServletRequest request, boolean perUser) {
        if (perUser) {
            var auth = SecurityContextHolder.getContext().getAuthentication();
            if (auth != null && auth.getPrincipal() instanceof PlatformUser principal) {
                return "u:" + principal.getId();
            }
        }
        String addr = request.getRemoteAddr();
        return "ip:" + (addr == null ? "unknown" : addr);
    }

    private boolean tryAcquire(String key, int limit, long now) {
        if (buckets.size() > MAX_BUCKETS) {
            long cutoff = now - WINDOW_MILLIS;
            buckets.entrySet().removeIf(entry -> {
                ArrayDeque<Long> deque = entry.getValue();
                synchronized (deque) {
                    while (!deque.isEmpty() && deque.peekFirst() <= cutoff) deque.pollFirst();
                    return deque.isEmpty();
                }
            });
        }
        ArrayDeque<Long> timestamps = buckets.computeIfAbsent(key, ignored -> new ArrayDeque<>());
        synchronized (timestamps) {
            long cutoff = now - WINDOW_MILLIS;
            while (!timestamps.isEmpty() && timestamps.peekFirst() <= cutoff) {
                timestamps.pollFirst();
            }
            if (timestamps.size() >= limit) {
                return false;
            }
            timestamps.addLast(now);
            return true;
        }
    }

    private record Rule(String bucket, int limit, boolean perUser) {}
}
