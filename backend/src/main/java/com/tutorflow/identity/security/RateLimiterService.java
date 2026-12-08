package com.tutorflow.identity.security;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.ConcurrentHashMap;

import com.tutorflow.common.config.AuthProperties;
import com.tutorflow.common.error.ApiException;
import com.tutorflow.common.error.ErrorCode;
import org.springframework.stereotype.Service;

/**
 * Thread-safe sliding-window rate limiter protecting authentication endpoints against brute-force abuse.
 */
@Service
public class RateLimiterService {

    private final AuthProperties authProperties;
    private final Clock clock;
    private final ConcurrentHashMap<String, Deque<Instant>> buckets = new ConcurrentHashMap<>();

    public RateLimiterService(AuthProperties authProperties, Clock clock) {
        this.authProperties = authProperties;
        this.clock = clock;
    }

    public void checkAllowed(String bucketKey, int maxAttempts, int windowSeconds) {
        if (!authProperties.rateLimit().enabled()) {
            return;
        }
        Instant now = clock.instant();
        Instant cutoff = now.minusSeconds(windowSeconds);
        Deque<Instant> timestamps = buckets.get(bucketKey);
        if (timestamps == null) {
            return;
        }
        synchronized (timestamps) {
            pruneExpired(timestamps, cutoff);
            if (timestamps.size() >= maxAttempts) {
                Instant oldest = timestamps.peekFirst();
                long retryAfter = oldest != null
                        ? Math.max(1L, oldest.plusSeconds(windowSeconds).getEpochSecond() - now.getEpochSecond())
                        : windowSeconds;
                throw new ApiException(
                        ErrorCode.RATE_LIMIT_EXCEEDED,
                        "Too many authentication requests. Please wait before retrying.",
                        retryAfter,
                        null
                );
            }
        }
    }

    public void recordAttempt(String bucketKey, int windowSeconds) {
        if (!authProperties.rateLimit().enabled()) {
            return;
        }
        Instant now = clock.instant();
        Instant cutoff = now.minusSeconds(windowSeconds);
        Deque<Instant> timestamps = buckets.computeIfAbsent(bucketKey, k -> new ArrayDeque<>());
        synchronized (timestamps) {
            pruneExpired(timestamps, cutoff);
            timestamps.addLast(now);
        }
    }

    public void checkAndRecord(String bucketKey, int maxAttempts, int windowSeconds) {
        if (!authProperties.rateLimit().enabled()) {
            return;
        }
        Instant now = clock.instant();
        Instant cutoff = now.minusSeconds(windowSeconds);
        Deque<Instant> timestamps = buckets.computeIfAbsent(bucketKey, k -> new ArrayDeque<>());
        synchronized (timestamps) {
            pruneExpired(timestamps, cutoff);
            if (timestamps.size() >= maxAttempts) {
                Instant oldest = timestamps.peekFirst();
                long retryAfter = oldest != null
                        ? Math.max(1L, oldest.plusSeconds(windowSeconds).getEpochSecond() - now.getEpochSecond())
                        : windowSeconds;
                throw new ApiException(
                        ErrorCode.RATE_LIMIT_EXCEEDED,
                        "Too many authentication requests. Please wait before retrying.",
                        retryAfter,
                        null
                );
            }
            timestamps.addLast(now);
        }
    }

    public void reset(String bucketKey) {
        buckets.remove(bucketKey);
    }

    public void clearAll() {
        buckets.clear();
    }

    private void pruneExpired(Deque<Instant> timestamps, Instant cutoff) {
        while (!timestamps.isEmpty() && !timestamps.peekFirst().isAfter(cutoff)) {
            timestamps.removeFirst();
        }
    }
}
