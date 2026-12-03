package com.callforge.identity;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Per-IP fixed-window limit for unauthenticated, abuse-prone endpoints: login, second factor,
 * sign-up and the customer-facing capability links. In-memory per instance; account lockout
 * ({@link LoginThrottle}) is the cross-instance guard against password guessing.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
class RateLimitFilter extends OncePerRequestFilter {

    private static final long WINDOW_MILLIS = 60_000;

    private final int authPerMinute;
    private final int publicPerMinute;
    private final ConcurrentHashMap<String, Window> windows = new ConcurrentHashMap<>();

    RateLimitFilter(@Value("${callforge.security.rate-limit.auth-per-minute:30}") int authPerMinute,
                    @Value("${callforge.security.rate-limit.public-per-minute:120}") int publicPerMinute) {
        this.authPerMinute = authPerMinute;
        this.publicPerMinute = publicPerMinute;
    }

    private record Window(long start, AtomicInteger count) {
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return bucket(request) == null;
    }

    private static String bucket(HttpServletRequest request) {
        String path = request.getRequestURI();
        if ("POST".equals(request.getMethod()) && (path.startsWith("/api/v1/auth/login") || path.equals("/api/v1/signup"))) {
            return "auth";
        }
        if (path.startsWith("/api/v1/public/")) return "public";
        return null;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String bucket = bucket(request);
        int limit = "auth".equals(bucket) ? authPerMinute : publicPerMinute;
        long now = System.currentTimeMillis();
        String key = bucket + "|" + request.getRemoteAddr();
        Window w = windows.compute(key, (k, old) ->
                old == null || now - old.start() >= WINDOW_MILLIS ? new Window(now, new AtomicInteger()) : old);
        if (w.count().incrementAndGet() > limit) {
            long retry = Math.max(1, (w.start() + WINDOW_MILLIS - now + 999) / 1000);
            response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
            response.setHeader("Retry-After", String.valueOf(retry));
            response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
            response.getWriter().write("""
                    {"type":"about:blank","title":"Too Many Requests","status":429,"code":"rate-limited",\
                    "detail":"Too many requests. Try again in a minute.","retryAfterSeconds":%d}""".formatted(retry));
            return;
        }
        if (windows.size() > 50_000) windows.entrySet().removeIf(e -> now - e.getValue().start() >= WINDOW_MILLIS);
        chain.doFilter(request, response);
    }
}
