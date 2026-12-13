package com.diagramio.infrastructure.security;

import com.diagramio.domain.auth.PasswordHasher;
import com.diagramio.domain.exception.ServiceUnavailableException;
import com.diagramio.domain.ratelimit.RateLimit;
import com.diagramio.domain.ratelimit.RateLimiter;

/**
 * Admission control for BCrypt work. The fixed key makes the configured bucket a shared budget; when the configured
 * limiter uses Redis, instances share that budget. This decorator belongs inside {@link BoundedPasswordHasher}, so
 * the local concurrency permit is acquired first and released if the rate budget rejects the operation.
 */
public final class RateLimitedPasswordHasher implements PasswordHasher {

    private static final String HASH_BUDGET_KEY = "all";
    private static final String REJECTION_MESSAGE = "Password hashing capacity is temporarily exhausted, please retry";

    private final PasswordHasher delegate;
    private final RateLimiter rateLimiter;
    private final RateLimit rateLimit;

    public RateLimitedPasswordHasher(PasswordHasher delegate, RateLimiter rateLimiter, RateLimit rateLimit) {
        this.delegate = delegate;
        this.rateLimiter = rateLimiter;
        this.rateLimit = rateLimit;
    }

    @Override
    public String hash(String rawPassword) {
        return withPermit(() -> delegate.hash(rawPassword));
    }

    @Override
    public boolean matches(String rawPassword, String passwordHash) {
        return withPermit(() -> delegate.matches(rawPassword, passwordHash));
    }

    private <T> T withPermit(java.util.function.Supplier<T> work) {
        RateLimiter.Decision decision = rateLimiter.tryConsume(HASH_BUDGET_KEY, rateLimit);
        if (!decision.allowed()) {
            throw new ServiceUnavailableException(REJECTION_MESSAGE, decision.retryAfter());
        }
        return work.get();
    }
}
