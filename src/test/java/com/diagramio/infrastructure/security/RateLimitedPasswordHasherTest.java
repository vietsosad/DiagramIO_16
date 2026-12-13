package com.diagramio.infrastructure.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.diagramio.config.PasswordHashingProperties;
import com.diagramio.config.RateLimitProperties;
import com.diagramio.config.RateLimitConfig;
import com.diagramio.domain.auth.PasswordHasher;
import com.diagramio.domain.exception.ServiceUnavailableException;
import com.diagramio.domain.ratelimit.RateLimit;
import com.diagramio.domain.ratelimit.RateLimiter;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Queue;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class RateLimitedPasswordHasherTest {

    private static final RateLimit LIMIT = new RateLimit("password-hashing", 1, Duration.ofSeconds(1));

    @Test
    void rejectsHashBeforeCallingDelegateWhenRateBudgetIsEmpty() {
        RecordingRateLimiter limiter = new RecordingRateLimiter(
                RateLimiter.Decision.ALLOWED, RateLimiter.Decision.rejected(Duration.ofMillis(400)));
        RecordingHasher delegate = new RecordingHasher();
        RateLimitedPasswordHasher hasher = new RateLimitedPasswordHasher(delegate, limiter, LIMIT);

        assertThat(hasher.hash("password")).isEqualTo("hashed");
        assertThatThrownBy(() -> hasher.hash("password-2"))
                .isInstanceOf(ServiceUnavailableException.class)
                .hasMessage("Password hashing capacity is temporarily exhausted, please retry")
                .satisfies(error -> assertThat(((ServiceUnavailableException) error).retryAfter())
                        .isEqualTo(Duration.ofMillis(400)));

        assertThat(delegate.hashCalls).hasValue(1);
        assertThat(limiter.calls).hasValue(2);
        assertThat(limiter.lastKey).isEqualTo("all");
        assertThat(limiter.lastLimit).isEqualTo(LIMIT);
    }

    @Test
    void rateLimitsMatchesAsWellAsHash() {
        RecordingRateLimiter limiter = new RecordingRateLimiter(
                RateLimiter.Decision.ALLOWED, RateLimiter.Decision.rejected(Duration.ofMillis(400)));
        RecordingHasher delegate = new RecordingHasher();
        RateLimitedPasswordHasher hasher = new RateLimitedPasswordHasher(delegate, limiter, LIMIT);

        assertThat(hasher.matches("password", "hash")).isTrue();
        assertThatThrownBy(() -> hasher.hash("password"))
                .isInstanceOf(ServiceUnavailableException.class);

        assertThat(delegate.matchCalls).hasValue(1);
        assertThat(delegate.hashCalls).hasValue(0);
    }

    @Test
    void configurationWrapsBcryptWithTheOptionalRateLimit() {
        RecordingRateLimiter limiter = new RecordingRateLimiter(
                RateLimiter.Decision.ALLOWED, RateLimiter.Decision.rejected(Duration.ofMillis(400)));
        PasswordHashingProperties properties = new PasswordHashingProperties(true, 1, Duration.ofSeconds(1),
                true, 1, Duration.ofHours(1));
        RateLimitProperties rateProperties = new RateLimitProperties(true, "",
                new RateLimitProperties.Limit(20L, Duration.ofMinutes(1)),
                new RateLimitProperties.Limit(60L, Duration.ofMinutes(1)),
                new RateLimitProperties.Limit(5L, Duration.ofMinutes(15)), 100_000);
        PasswordHasher hasher = new RateLimitConfig().boundedPasswordHasher(
                new BCryptPasswordHasher(), properties, rateProperties, limiter, new SimpleMeterRegistry());

        String hash = hasher.hash("secret123");
        assertThat(hash).startsWith("$2");
        assertThatThrownBy(() -> hasher.matches("secret123", hash))
                .isInstanceOfSatisfying(ServiceUnavailableException.class,
                        error -> assertThat(error.retryAfter()).isEqualTo(Duration.ofMillis(400)));
        assertThat(limiter.calls).hasValue(2);
    }

    @Test
    void configurationRejectsHashRateLimitWhenGeneralLimiterIsDisabled() {
        PasswordHashingProperties properties = new PasswordHashingProperties(true, 1, Duration.ofSeconds(1),
                true, 1, Duration.ofSeconds(1));
        RateLimitProperties rateProperties = new RateLimitProperties(false, "",
                new RateLimitProperties.Limit(20L, Duration.ofMinutes(1)),
                new RateLimitProperties.Limit(60L, Duration.ofMinutes(1)),
                new RateLimitProperties.Limit(5L, Duration.ofMinutes(15)), 100_000);

        assertThatThrownBy(() -> new RateLimitConfig().boundedPasswordHasher(
                new BCryptPasswordHasher(), properties, rateProperties, RateLimiter.UNLIMITED,
                new SimpleMeterRegistry()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("BCrypt rate limiting requires diagramio.rate-limit.enabled=true");
    }

    private static final class RecordingRateLimiter implements RateLimiter {

        private final Queue<Decision> decisions = new ArrayDeque<>();
        private final AtomicInteger calls = new AtomicInteger();
        private String lastKey;
        private RateLimit lastLimit;

        RecordingRateLimiter(Decision... decisions) {
            this.decisions.addAll(java.util.List.of(decisions));
        }

        @Override
        public Decision tryConsume(String key, RateLimit limit) {
            calls.incrementAndGet();
            lastKey = key;
            lastLimit = limit;
            return decisions.remove();
        }

        @Override
        public void refund(String key, RateLimit limit) {
            throw new AssertionError("hash rate limiter should not refund after work starts");
        }

        @Override
        public void reset(String key, RateLimit limit) {
            throw new AssertionError("hash rate limiter should not reset its shared budget");
        }
    }

    private static final class RecordingHasher implements PasswordHasher {

        private final AtomicInteger hashCalls = new AtomicInteger();
        private final AtomicInteger matchCalls = new AtomicInteger();

        @Override
        public String hash(String rawPassword) {
            hashCalls.incrementAndGet();
            return "hashed";
        }

        @Override
        public boolean matches(String rawPassword, String passwordHash) {
            matchCalls.incrementAndGet();
            return true;
        }
    }
}
