package com.tomatolive.config;

import com.tomatolive.common.AuthPrincipal;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Duration;

/** Fixed-window limit in Redis: 300 requests per user, or 20 logins per IP, every 10 seconds. */
@Component
public class RateLimitFilter extends OncePerRequestFilter {

    private final StringRedisTemplate redis;

    public RateLimitFilter(StringRedisTemplate redis) {
        this.redis = redis;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        String key = null;
        int limit = 300;
        if (authentication != null && authentication.getPrincipal() instanceof AuthPrincipal principal) {
            key = "rate:user:" + principal.id();
        } else if (request.getRequestURI().equals("/api/auth/login")) {
            key = "rate:login:" + request.getRemoteAddr();
            limit = 20;
        }
        if (key != null && count(key) > limit) {
            response.setStatus(429);
            response.setHeader("Retry-After", "10");
            response.setContentType("application/json");
            response.getWriter().write("{\"timestamp\":\"" + java.time.Instant.now()
                    + "\",\"status\":429,\"error\":\"Too Many Requests\",\"message\":\"Rate limit exceeded\","
                    + "\"path\":\"" + request.getRequestURI() + "\"}");
            return;
        }
        chain.doFilter(request, response);
    }

    private long count(String key) {
        try {
            Long count = redis.opsForValue().increment(key);
            if (count != null && count == 1) {
                redis.expire(key, Duration.ofSeconds(10));
            }
            return count == null ? 0 : count;
        } catch (RuntimeException redisDown) {
            return 0; // a limiter problem must not take the API down
        }
    }
}
