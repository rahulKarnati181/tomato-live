package com.rahulkarnati.tomato.common;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.RedisSystemException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.time.Duration;
import java.util.Map;

// counts requests per person per minute in Redis, so the limit holds across several app copies
@Slf4j
@Component
@RequiredArgsConstructor
public class RateLimiter implements HandlerInterceptor, WebMvcConfigurer {

    // POST path -> requests allowed per minute; anything else is not limited
    private static final Map<String, Integer> LIMITS = Map.of(
            "/api/support/ask", 20,    // each question costs LLM quota
            "/api/auth/login", 60,     // slows down password guessing
            "/api/orders", 300);

    private final StringRedisTemplate redis;

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(this).addPathPatterns(LIMITS.keySet().toArray(new String[0]));
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        Integer limit = LIMITS.get(request.getRequestURI());
        if (limit == null || !request.getMethod().equals("POST")
                || request.getDispatcherType() != DispatcherType.REQUEST) return true;

        // logged-in users are counted by user id, everyone else by IP address
        String who = request.getUserPrincipal() != null ? request.getUserPrincipal().getName() : request.getRemoteAddr();
        long now = System.currentTimeMillis() / 1000;
        long used = count("rate:" + request.getRequestURI() + ":" + who + ":" + now / 60);

        response.setHeader("X-RateLimit-Limit", String.valueOf(limit));
        response.setHeader("X-RateLimit-Remaining", String.valueOf(Math.max(0, limit - used)));
        if (used > limit) {
            response.setHeader("Retry-After", String.valueOf(60 - now % 60));
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "RATE_LIMITED", "Too many requests, try again shortly");
        }
        return true;
    }

    private long count(String key) {
        try {
            Long used = redis.opsForValue().increment(key);   // atomic, so parallel requests are all counted
            if (used != null && used == 1) redis.expire(key, Duration.ofMinutes(2));
            return used == null ? 0 : used;
        } catch (RedisConnectionFailureException | RedisSystemException e) {
            log.warn("Rate limiter skipped, Redis is unavailable");
            return 0;   // better to serve customers without a limit than to block everyone
        }
    }
}