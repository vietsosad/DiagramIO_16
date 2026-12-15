package com.diagramio.infrastructure.security;

import com.diagramio.domain.auth.PasswordHasher;
import com.diagramio.domain.exception.ServiceUnavailableException;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.FunctionCounter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.time.Duration;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * Bulkhead cho BCrypt (B5, ADR-0007): tối đa {@code maxConcurrent} phép băm chạy cùng lúc trong một instance. BCrypt cố
 * ý tốn CPU (khoảng 70-120 ms một lần); không có trần thì một đợt đăng nhập dồn dập chiếm hết CPU và mọi endpoint khác
 * chậm theo. Request vượt trần chờ tối đa {@code maxWait} (hàng đợi công bằng, đến trước được trước), quá thì nhận 503
 * kèm {@code Retry-After} thay vì xếp hàng mãi.
 *
 * <p>Tùy chọn thêm một trần CPU trung bình ({@link HashingCpuBudget}, ADR-0007 mục 3b): bulkhead không xuống dưới một
 * phép băm cùng lúc, tức một nhân chạy liên tục; trần CPU giữ phần dành cho băm nhỏ hơn thế. Request được đặt lượt
 * trước khi chờ bulkhead; lượt đã quá {@code maxWait} thì bị từ chối ngay, với {@code Retry-After} tới lượt kế tiếp.
 * Cả hai bước chung một khoảng chờ {@code maxWait}.
 *
 * <p>Số liệu: {@code diagramio_password_hashing_active} (đang băm), {@code diagramio_password_hashing_rejected_total}
 * theo {@code reason} ({@code concurrency}: chờ bulkhead quá lâu; {@code cpu}: quá trần CPU),
 * {@code diagramio_password_hashing_wait_seconds} (thời gian chờ tới lượt), {@code diagramio_password_hashing_cpu_seconds_total}
 * (thời gian CPU của các phép băm) và, khi có trần CPU, {@code diagramio_password_hashing_cost_seconds} (giá ước tính
 * của một phép băm).
 */
public final class BoundedPasswordHasher implements PasswordHasher {

    static final String BUSY_MESSAGE = "Too many sign-in requests are being processed, please retry";

    private static final ThreadMXBean THREADS = ManagementFactory.getThreadMXBean();

    private final PasswordHasher delegate;
    private final int maxConcurrent;
    private final long maxWaitNanos;
    private final Semaphore permits;
    private final HashingCpuBudget budget;
    private final LongSupplier wallClock;
    private final LongSupplier cpuClock;
    private final Sleeper sleeper;
    private final Counter rejectedConcurrency;
    private final Counter rejectedCpu;
    private final Timer waits;
    private final LongAdder cpuNanos = new LongAdder();

    public BoundedPasswordHasher(PasswordHasher delegate, int maxConcurrent, Duration maxWait, MeterRegistry registry) {
        this(delegate, maxConcurrent, maxWait, 0, 1, registry);
    }

    /**
     * @param cpuBudgetCores trần CPU trung bình cho băm, tính bằng nhân; 0 là không có trần (chỉ bulkhead)
     * @param cpuBurst       số phép băm được chạy liền nhau sau một lúc rảnh khi có trần CPU
     */
    public BoundedPasswordHasher(PasswordHasher delegate, int maxConcurrent, Duration maxWait, double cpuBudgetCores,
                                 int cpuBurst, MeterRegistry registry) {
        this(delegate, maxConcurrent, maxWait, cpuBudgetCores > 0 ? new HashingCpuBudget(cpuBudgetCores, cpuBurst) : null,
                registry, System::nanoTime, BoundedPasswordHasher::currentThreadCpuNanos, TimeUnit.NANOSECONDS::sleep);
    }

    BoundedPasswordHasher(PasswordHasher delegate, int maxConcurrent, Duration maxWait, HashingCpuBudget budget,
                          MeterRegistry registry, LongSupplier wallClock, LongSupplier cpuClock, Sleeper sleeper) {
        if (maxConcurrent < 1) {
            throw new IllegalArgumentException("maxConcurrent must be at least 1: " + maxConcurrent);
        }
        this.delegate = delegate;
        this.maxConcurrent = maxConcurrent;
        this.maxWaitNanos = maxWait.toNanos();
        this.permits = new Semaphore(maxConcurrent, true);
        this.budget = budget;
        this.wallClock = wallClock;
        this.cpuClock = cpuClock;
        this.sleeper = sleeper;
        Gauge.builder("diagramio.password_hashing.active", this, BoundedPasswordHasher::active)
                .description("Số phép băm mật khẩu đang chạy").register(registry);
        this.rejectedConcurrency = rejected("concurrency", registry);
        this.rejectedCpu = rejected("cpu", registry);
        this.waits = Timer.builder("diagramio.password_hashing.wait")
                .description("Thời gian chờ tới lượt băm mật khẩu").register(registry);
        FunctionCounter.builder("diagramio.password_hashing.cpu", cpuNanos, adder -> adder.sum() / 1e9)
                .baseUnit("seconds").description("Thời gian CPU của các phép băm mật khẩu").register(registry);
        if (budget != null) {
            Gauge.builder("diagramio.password_hashing.cost", budget, b -> b.costNanos() / 1e9).baseUnit("seconds")
                    .description("Thời gian CPU ước tính của một phép băm mật khẩu").register(registry);
        }
    }

    @Override
    public String hash(String rawPassword) {
        return bounded(() -> delegate.hash(rawPassword));
    }

    @Override
    public boolean matches(String rawPassword, String passwordHash) {
        return bounded(() -> delegate.matches(rawPassword, passwordHash));
    }

    public int maxConcurrent() {
        return maxConcurrent;
    }

    /** Trần CPU trung bình (nhân), 0 nếu không có. */
    public double cpuBudgetCores() {
        return budget == null ? 0 : budget.cores();
    }

    int active() {
        return maxConcurrent - permits.availablePermits();
    }

    private <T> T bounded(Supplier<T> work) {
        long started = wallClock.getAsLong();
        HashingCpuBudget.Reservation turn = budget == null ? null : takeTurn(started);
        boolean acquired;
        try {
            long left = maxWaitNanos - (wallClock.getAsLong() - started);
            acquired = permits.tryAcquire(Math.max(0, left), TimeUnit.NANOSECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            acquired = false;
        }
        waits.record(wallClock.getAsLong() - started, TimeUnit.NANOSECONDS);
        if (!acquired) {
            if (turn != null) {
                budget.cancel(turn);
            }
            rejectedConcurrency.increment();
            throw new ServiceUnavailableException(BUSY_MESSAGE);
        }
        long cpuStart = cpuClock.getAsLong();
        long wallStart = wallClock.getAsLong();
        try {
            return work.get();
        } finally {
            long cpuEnd = cpuClock.getAsLong();
            long cost = cpuStart >= 0 && cpuEnd >= 0 ? cpuEnd - cpuStart : wallClock.getAsLong() - wallStart;
            permits.release();
            cpuNanos.add(Math.max(0, cost));
            if (turn != null) {
                budget.complete(turn, cost);
            }
        }
    }

    /** Đặt lượt trong trần CPU rồi chờ tới lượt; lượt quá {@code maxWait} thì từ chối ngay. */
    private HashingCpuBudget.Reservation takeTurn(long started) {
        HashingCpuBudget.Reservation turn = budget.reserve(started, maxWaitNanos);
        if (!turn.admitted()) {
            waits.record(0, TimeUnit.NANOSECONDS);
            rejectedCpu.increment();
            throw new ServiceUnavailableException(BUSY_MESSAGE, Duration.ofNanos(turn.retryAfterNanos()));
        }
        if (turn.waitNanos() > 0) {
            try {
                sleeper.sleep(turn.waitNanos());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                budget.cancel(turn);
                waits.record(wallClock.getAsLong() - started, TimeUnit.NANOSECONDS);
                rejectedCpu.increment();
                throw new ServiceUnavailableException(BUSY_MESSAGE);
            }
        }
        return turn;
    }

    private static Counter rejected(String reason, MeterRegistry registry) {
        return Counter.builder("diagramio.password_hashing.rejected").tag("reason", reason)
                .description("Số lần từ chối (503): chờ bulkhead quá lâu (concurrency) hoặc quá trần CPU (cpu)")
                .register(registry);
    }

    /** Thời gian CPU của luồng hiện tại (nano giây), -1 nếu JVM không đo được (khi đó dùng thời gian thực). */
    static long currentThreadCpuNanos() {
        try {
            return THREADS.isCurrentThreadCpuTimeSupported() ? THREADS.getCurrentThreadCpuTime() : -1;
        } catch (UnsupportedOperationException e) {
            return -1;
        }
    }

    /** Ngủ một khoảng nano giây; tách ra để test không phải ngủ thật. */
    @FunctionalInterface
    interface Sleeper {
        void sleep(long nanos) throws InterruptedException;
    }
}
