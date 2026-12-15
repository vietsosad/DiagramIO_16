package com.diagramio.domain.exception;

import java.time.Duration;

/**
 * Tạm thời không thực hiện được thao tác một cách an toàn, client nên thử lại (HTTP 503). Ví dụ: không ghi được dấu
 * "link đang đổi" lên cache dùng chung, nên nếu vẫn thu hồi link thì instance khác có thể còn dùng quyền cũ.
 *
 * <p>{@code retryAfter} là thời gian client nên chờ khi biết trước được (trần CPU của phép băm mật khẩu biết lượt kế
 * tiếp còn bao xa); null thì header {@code Retry-After} là 1 giây.
 */
public class ServiceUnavailableException extends DomainException {

    private final Duration retryAfter;

    public ServiceUnavailableException(String message) {
        this(message, null);
    }

    public ServiceUnavailableException(String message, Duration retryAfter) {
        super(message);
        this.retryAfter = retryAfter;
    }

    public Duration retryAfter() {
        return retryAfter;
    }
}
