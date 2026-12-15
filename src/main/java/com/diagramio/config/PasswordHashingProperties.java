package com.diagramio.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Bulkhead và trần CPU cho BCrypt (B5, ADR-0007 mục 3 và 3b), {@code diagramio.auth.hashing.*}.
 *
 * @param bulkhead      tắt thì phép băm chạy không giới hạn (bộ đo dùng để có cấu hình "trước B5")
 * @param maxConcurrent số phép băm tối đa chạy cùng lúc trong một instance; 0 là một nửa số CPU JVM thấy, ít nhất 1
 * @param maxWait       thời gian tối đa chờ tới lượt; quá thì 503 kèm {@code Retry-After}
 * @param cpuShare      trần CPU trung bình cho băm, tính bằng phần của số CPU JVM thấy (0,1 trên 3 CPU là 0,3 nhân);
 *                      0 là không có trần, chỉ bulkhead
 * @param cpuBurst      số phép băm được chạy liền nhau sau một lúc rảnh khi có trần CPU
 */
@ConfigurationProperties("diagramio.auth.hashing")
public record PasswordHashingProperties(@DefaultValue("true") boolean bulkhead,
                                        @DefaultValue("0") int maxConcurrent,
                                        @DefaultValue("1s") Duration maxWait,
                                        @DefaultValue("0") double cpuShare,
                                        @DefaultValue("3") int cpuBurst) {

    public PasswordHashingProperties {
        if (!(cpuShare >= 0 && cpuShare <= 1)) {
            throw new IllegalArgumentException("diagramio.auth.hashing.cpu-share must be between 0 and 1: " + cpuShare);
        }
        if (cpuBurst < 1) {
            throw new IllegalArgumentException("diagramio.auth.hashing.cpu-burst must be at least 1: " + cpuBurst);
        }
    }

    int effectiveMaxConcurrent() {
        return maxConcurrent > 0 ? maxConcurrent : Math.max(1, Runtime.getRuntime().availableProcessors() / 2);
    }

    /** Trần CPU tính bằng nhân trên số CPU JVM thấy; 0 là không có trần. */
    double cpuBudgetCores() {
        return cpuShare * Runtime.getRuntime().availableProcessors();
    }
}
