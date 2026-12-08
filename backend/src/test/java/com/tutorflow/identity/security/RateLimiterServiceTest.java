package com.tutorflow.identity.security;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicReference;

import com.tutorflow.common.config.AuthProperties;
import com.tutorflow.common.error.ApiException;
import com.tutorflow.common.error.ErrorCode;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RateLimiterServiceTest {

    @Test
    void enforcesWindowLimitsAndResetsAfterWindowElapses() {
        AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2026-12-08T10:00:00Z"));
        Clock mutableClock = new Clock() {
            @Override
            public ZoneOffset getZone() {
                return ZoneOffset.UTC;
            }

            @Override
            public Clock withZone(java.time.ZoneId zone) {
                return this;
            }

            @Override
            public Instant instant() {
                return now.get();
            }
        };

        AuthProperties props = new AuthProperties(
                7, 24, 30, false,
                new AuthProperties.RateLimit(true, 3, 5, 5, 10, 60)
        );
        RateLimiterService limiter = new RateLimiterService(props, mutableClock);

        limiter.checkAndRecord("login:email:test@tutorflow.app", 3, 60);
        limiter.checkAndRecord("login:email:test@tutorflow.app", 3, 60);
        limiter.checkAndRecord("login:email:test@tutorflow.app", 3, 60);

        assertThatThrownBy(() -> limiter.checkAndRecord("login:email:test@tutorflow.app", 3, 60))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> {
                    ApiException apiEx = (ApiException) ex;
                    assertThat(apiEx.errorCode()).isEqualTo(ErrorCode.RATE_LIMIT_EXCEEDED);
                    assertThat(apiEx.retryAfterSeconds()).isGreaterThan(0L);
                });

        // Advance clock past window -> allowed again
        now.set(now.get().plusSeconds(61));
        assertThatCode(() -> limiter.checkAndRecord("login:email:test@tutorflow.app", 3, 60))
                .doesNotThrowAnyException();

        // Explicit reset clears bucket immediately
        limiter.reset("login:email:test@tutorflow.app");
        assertThatCode(() -> limiter.checkAllowed("login:email:test@tutorflow.app", 3, 60))
                .doesNotThrowAnyException();
    }
}
