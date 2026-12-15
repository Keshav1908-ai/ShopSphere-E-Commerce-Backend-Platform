package com.shopsphere.security;

import com.shopsphere.config.AppProperties;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Clock;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Fixed-window rate limiter for sensitive endpoints (login, registration, token refresh,
 * password change), keyed by client IP and path. Protects against credential stuffing and
 * brute-force attempts.
 * <p>
 * The state is in-memory and therefore per instance, which matches this single-node, locally
 * deployed application. The client IP is taken from the socket ({@code getRemoteAddr()});
 * {@code X-Forwarded-For} is deliberately ignored because it is client-controlled unless a
 * trusted proxy sets it.
 */
public class RateLimitFilter extends OncePerRequestFilter {

    private static final int CLEANUP_THRESHOLD = 10_000;

    private final boolean enabled;
    private final int maxRequests;
    private final long windowMillis;
    private final Set<String> paths;
    private final Clock clock;
    private final JsonErrorWriter errorWriter;
    private final ConcurrentHashMap<String, Window> windows = new ConcurrentHashMap<>();

    public RateLimitFilter(AppProperties.RateLimit config, Clock clock, JsonErrorWriter errorWriter) {
        this.enabled = config.enabled();
        this.maxRequests = config.maxRequests();
        this.windowMillis = config.window().toMillis();
        this.paths = Set.copyOf(config.paths());
        this.clock = clock;
        this.errorWriter = errorWriter;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !enabled || !"POST".equals(request.getMethod()) && !"PUT".equals(request.getMethod())
                || !paths.contains(request.getRequestURI());
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        long now = clock.millis();
        String key = request.getRemoteAddr() + "|" + request.getRequestURI();
        Window window = windows.compute(key, (k, current) ->
                current == null || now - current.start >= windowMillis ? new Window(now) : current);
        int count = window.counter.incrementAndGet();

        if (windows.size() > CLEANUP_THRESHOLD) {
            windows.entrySet().removeIf(e -> now - e.getValue().start >= windowMillis);
        }

        response.setHeader("X-RateLimit-Limit", String.valueOf(maxRequests));
        response.setHeader("X-RateLimit-Remaining", String.valueOf(Math.max(0, maxRequests - count)));
        if (count > maxRequests) {
            long retryAfterSeconds = Math.max(1, (window.start + windowMillis - now + 999) / 1000);
            response.setHeader("Retry-After", String.valueOf(retryAfterSeconds));
            errorWriter.write(request, response, HttpStatus.TOO_MANY_REQUESTS, "RATE_LIMIT_EXCEEDED",
                    "Too many requests. Retry after " + retryAfterSeconds + " seconds.");
            return;
        }
        chain.doFilter(request, response);
    }

    private static final class Window {
        private final long start;
        private final AtomicInteger counter = new AtomicInteger();

        private Window(long start) {
            this.start = start;
        }
    }
}
