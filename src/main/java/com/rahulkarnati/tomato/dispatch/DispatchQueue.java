package com.rahulkarnati.tomato.dispatch;

import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.UUID;

// a sorted set used as a queue: oldest first, and an order can only be in it once
@Component
@RequiredArgsConstructor
public class DispatchQueue {
    private static final String KEY = "dispatch:queue";

    private final StringRedisTemplate redis;

    public void add(UUID orderId) {
        redis.opsForZSet().addIfAbsent(KEY, orderId.toString(), System.currentTimeMillis());
    }

    // waits up to 2 seconds for a job; each job goes to exactly one worker
    public UUID take() {
        var job = redis.opsForZSet().popMin(KEY, Duration.ofSeconds(2));
        return job == null || job.getValue() == null ? null : UUID.fromString(job.getValue());
    }
}