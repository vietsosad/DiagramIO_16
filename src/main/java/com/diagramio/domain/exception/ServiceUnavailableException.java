package com.diagramio.domain.exception;

import java.time.Duration;

/**
 * Tạm thời không thực hiện được thao tác một cách an toàn, client nên thử lại (HTTP 503). Ví dụ: không ghi được dấu
 * "link đang đổi" lên cache dùng chung, nên nếu vẫn thu hồi link thì instance khác có thể còn dùng quyền cũ.
 */
public class ServiceUnavailableException extends DomainException {

    private final Duration retryAfter;

    public ServiceUnavailableException(String message) {
        this(message, null);
    }

    /** Tạo lỗi tạm thời với thời gian chờ gợi ý cụ thể. */
    public ServiceUnavailableException(String message, Duration retryAfter) {
        super(message);
        this.retryAfter = retryAfter;
    }

    /** Có thể null với các lỗi tạm thời chưa cung cấp thời gian chờ riêng. */
    public Duration retryAfter() {
        return retryAfter;
    }
}
