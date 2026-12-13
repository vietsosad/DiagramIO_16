package com.diagramio.config;

import com.diagramio.domain.ratelimit.RateLimit;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Bulkhead cho BCrypt (B5, ADR-0007), {@code diagramio.auth.hashing.*}.
 *
 * @param bulkhead      tắt thì phép băm chạy không giới hạn (bộ đo dùng để có cấu hình "trước B5")
 * @param maxConcurrent số phép băm tối đa chạy cùng lúc trong một instance; 0 là một nửa số CPU JVM thấy, ít nhất 1
 * @param maxWait       thời gian tối đa chờ tới lượt; quá thì 503 kèm {@code Retry-After}
 * @param rateLimitEnabled bật thử nghiệm giới hạn tốc độ BCrypt; mặc định tắt để giữ hành vi B5 hiện tại
 * @param rateLimitCapacity số token ban đầu trong bucket tốc độ BCrypt
 * @param rateLimitPeriod thời gian để bucket nạp đầy
 */
@ConfigurationProperties("diagramio.auth.hashing")
public record PasswordHashingProperties(@DefaultValue("true") boolean bulkhead,
                                        @DefaultValue("0") int maxConcurrent,
                                        @DefaultValue("1s") Duration maxWait,
                                        @DefaultValue("false") boolean rateLimitEnabled,
                                        @DefaultValue("1") long rateLimitCapacity,
                                        @DefaultValue("333ms") Duration rateLimitPeriod) {

    public RateLimit rateLimit() {
        return new RateLimit("password-hashing", rateLimitCapacity, rateLimitPeriod);
    }

    int effectiveMaxConcurrent() {
        return maxConcurrent > 0 ? maxConcurrent : Math.max(1, Runtime.getRuntime().availableProcessors() / 2);
    }
}
