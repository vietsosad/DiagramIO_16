package com.diagramio.e2e;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.web.server.LocalManagementPort;
import org.springframework.test.context.TestPropertySource;

/**
 * Trần CPU cho BCrypt (ADR-0007 mục 3b) qua HTTP, với app thật và BCrypt thật. Trần rất thấp (một phần vạn số CPU):
 * mỗi phép băm tốn vài chục mili giây CPU, nên lượt kế tiếp sau burst cách hàng giây, xa hơn {@code max-wait}.
 */
@TestPropertySource(properties = {
        "diagramio.auth.hashing.cpu-share=0.0001",
        "diagramio.auth.hashing.cpu-burst=2",
        "diagramio.auth.hashing.max-wait=2s"})
class PasswordHashingBudgetE2eTest extends E2eTestBase {

    @LocalManagementPort
    private int managementPort;

    @Test
    void hashingBeyondTheCpuBudgetIsRejectedAtOnceWhileEverythingElseKeepsWorking() {
        String username = "h" + uniq();
        String email = username + "@e2e.test";
        // Hai phép băm của burst: đăng ký rồi đăng nhập
        assertStatus(register(username, email, PASSWORD), 201);
        Res first = login(email, PASSWORD);
        assertStatus(first, 200);
        String accessToken = first.json().path("accessToken").asText();

        long started = System.nanoTime();
        Res busy = login(email, PASSWORD);
        long tookMs = (System.nanoTime() - started) / 1_000_000;

        assertError(busy, 503);
        assertThat(busy.json().path("error").asText()).isEqualTo("Service Unavailable");
        assertThat(busy.json().path("message").asText())
                .isEqualTo("Too many sign-in requests are being processed, please retry");
        assertThat(busy.json().path("path").asText()).isEqualTo(API + "/auth/login");
        // Lượt kế tiếp còn xa hơn max-wait (2 giây): từ chối ngay thay vì giữ request chờ cho hết max-wait, và báo
        // client chờ tới gần lượt đó thay vì 1 giây như khi bulkhead đầy
        assertThat(tookMs).isLessThan(1_500);
        assertThat(Long.parseLong(busy.header("Retry-After"))).isGreaterThanOrEqualTo(2);

        // Các endpoint không băm mật khẩu không bị ảnh hưởng
        assertStatus(get(API + "/health").send(), 200);
        assertStatus(get(API + "/users/me").bearer(accessToken).send(), 200);

        String metrics = get("http://127.0.0.1:" + managementPort + "/actuator/prometheus")
                .header("Accept", "text/plain").send().body();
        assertThat(sample(metrics, "diagramio_password_hashing_rejected_total{", "reason=\"cpu\"")).isEqualTo(1.0);
        assertThat(sample(metrics, "diagramio_password_hashing_rejected_total{", "reason=\"concurrency\""))
                .isZero();
        // Hai phép băm đã chạy: thời gian CPU của chúng và giá ước tính của một lần
        assertThat(sample(metrics, "diagramio_password_hashing_cpu_seconds_total", "")).isPositive();
        assertThat(sample(metrics, "diagramio_password_hashing_cost_seconds", "")).isPositive();
    }

    /** Giá trị của dòng đầu tiên bắt đầu bằng {@code name} và chứa {@code label} trong bản xuất của Prometheus. */
    private static double sample(String metrics, String name, String label) {
        return Arrays.stream(metrics.split("\n"))
                .filter(line -> line.startsWith(name) && line.contains(label))
                .findFirst()
                .map(line -> Double.parseDouble(line.substring(line.lastIndexOf(' ') + 1).trim()))
                .orElseThrow(() -> new AssertionError("no sample " + name + " " + label + " in:\n" + metrics));
    }
}
