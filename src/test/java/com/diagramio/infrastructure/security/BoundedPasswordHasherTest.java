package com.diagramio.infrastructure.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.diagramio.domain.auth.PasswordHasher;
import com.diagramio.domain.exception.ServiceUnavailableException;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class BoundedPasswordHasherTest {

    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    private final ExecutorService pool = Executors.newCachedThreadPool();
    private final BlockingHasher slow = new BlockingHasher();

    @AfterEach
    void stop() {
        slow.release.countDown();
        pool.shutdownNow();
    }

    @Test
    void delegatesHashAndMatches() {
        BoundedPasswordHasher hasher = new BoundedPasswordHasher(new BCryptPasswordHasher(), 1, Duration.ofSeconds(1),
                registry);

        String hash = hasher.hash("secret123");

        assertThat(hasher.matches("secret123", hash)).isTrue();
        assertThat(hasher.matches("wrong", hash)).isFalse();
        assertThat(active()).isZero();
    }

    @Test
    void runsAtMostMaxConcurrentHashesAndRejectsAfterMaxWait() throws Exception {
        BoundedPasswordHasher hasher = new BoundedPasswordHasher(slow, 2, Duration.ofMillis(200), registry);
        Future<Boolean> first = pool.submit(() -> hasher.matches("a", "h"));
        Future<Boolean> second = pool.submit(() -> hasher.matches("b", "h"));
        slow.awaitRunning(2);
        assertThat(active()).isEqualTo(2.0);

        long started = System.nanoTime();
        assertThatThrownBy(() -> hasher.matches("c", "h"))
                .isInstanceOf(ServiceUnavailableException.class)
                .hasMessage("Too many sign-in requests are being processed, please retry");

        // Chờ hết maxWait rồi mới từ chối, và không băm gì
        assertThat(Duration.ofNanos(System.nanoTime() - started)).isGreaterThanOrEqualTo(Duration.ofMillis(190));
        assertThat(slow.calls.get()).isEqualTo(2);
        assertThat(rejected("concurrency").count()).isEqualTo(1.0);
        assertThat(registry.get("diagramio.password_hashing.wait").timer().count()).isEqualTo(3);

        slow.release.countDown();
        assertThat(first.get(5, TimeUnit.SECONDS)).isTrue();
        assertThat(second.get(5, TimeUnit.SECONDS)).isTrue();
        assertThat(active()).isZero();
    }

    @Test
    void waitingRequestRunsAsSoonAsAPermitIsFreed() throws Exception {
        BoundedPasswordHasher hasher = new BoundedPasswordHasher(slow, 1, Duration.ofSeconds(5), registry);
        Future<Boolean> first = pool.submit(() -> hasher.matches("a", "h"));
        slow.awaitRunning(1);
        Future<Boolean> waiting = pool.submit(() -> hasher.matches("b", "h"));
        Thread.sleep(100);
        assertThat(waiting).isNotDone();
        assertThat(slow.calls.get()).isEqualTo(1);

        slow.release.countDown();

        assertThat(first.get(5, TimeUnit.SECONDS)).isTrue();
        assertThat(waiting.get(5, TimeUnit.SECONDS)).isTrue();
        assertThat(rejected("concurrency").count()).isZero();
    }

    @Test
    void permitIsReturnedWhenTheDelegateFails() {
        PasswordHasher failing = new PasswordHasher() {
            @Override
            public String hash(String rawPassword) {
                throw new IllegalStateException("boom");
            }

            @Override
            public boolean matches(String rawPassword, String passwordHash) {
                throw new IllegalStateException("boom");
            }
        };
        BoundedPasswordHasher hasher = new BoundedPasswordHasher(failing, 1, Duration.ofMillis(10), registry);

        for (int i = 0; i < 3; i++) {
            assertThatThrownBy(() -> hasher.hash("x")).isInstanceOf(IllegalStateException.class);
        }
        assertThat(active()).isZero();
        assertThat(rejected("concurrency").count()).isZero();
    }

    @Test
    void interruptedWhileWaitingIsRejectedAndKeepsTheInterruptFlag() throws Exception {
        BoundedPasswordHasher hasher = new BoundedPasswordHasher(slow, 1, Duration.ofSeconds(30), registry);
        pool.submit(() -> hasher.matches("a", "h"));
        slow.awaitRunning(1);
        AtomicReference<Throwable> thrown = new AtomicReference<>();
        AtomicBoolean stillInterrupted = new AtomicBoolean();
        Thread waiter = new Thread(() -> {
            try {
                hasher.matches("b", "h");
            } catch (RuntimeException e) {
                thrown.set(e);
                stillInterrupted.set(Thread.currentThread().isInterrupted());
            }
        });
        waiter.start();
        Thread.sleep(100);

        waiter.interrupt();
        waiter.join(5000);

        assertThat(thrown.get()).isInstanceOf(ServiceUnavailableException.class);
        assertThat(stillInterrupted).isTrue();
        assertThat(slow.calls.get()).isEqualTo(1);
        assertThat(active()).isEqualTo(1.0);
    }

    @Test
    void rejectsANonPositiveLimit() {
        assertThatThrownBy(() -> new BoundedPasswordHasher(slow, 0, Duration.ofSeconds(1), registry))
                .isInstanceOf(IllegalArgumentException.class);
    }

    // --- Trần CPU (ADR-0007 mục 3b): đồng hồ, CPU và giấc ngủ đều giả, nên lịch tính được chính xác

    private static final long MS = 1_000_000L;

    private final AtomicLong wall = new AtomicLong(-7_000 * MS);
    private final AtomicLong cpu = new AtomicLong(3_000 * MS);
    private final List<Long> sleeps = new ArrayList<>();

    /** Phép băm giả tốn đúng costMs mili giây CPU. */
    private PasswordHasher burning(long costMs) {
        return new PasswordHasher() {
            @Override
            public String hash(String rawPassword) {
                cpu.addAndGet(costMs * MS);
                return "h";
            }

            @Override
            public boolean matches(String rawPassword, String passwordHash) {
                cpu.addAndGet(costMs * MS);
                return true;
            }
        };
    }

    private BoundedPasswordHasher budgeted(PasswordHasher delegate, HashingCpuBudget budget, Duration maxWait) {
        return new BoundedPasswordHasher(delegate, 1, maxWait, budget, registry, wall::get, cpu::get, nanos -> {
            sleeps.add(nanos);
            wall.addAndGet(nanos);
        });
    }

    @Test
    void cpuBudgetSpacesHashesByTheirMeasuredCpu() {
        // 0,5 nhân, burst 1, mỗi phép băm tốn 100 ms CPU: lượt sau cách lượt trước 200 ms
        HashingCpuBudget budget = new HashingCpuBudget(0.5, 1);
        BoundedPasswordHasher hasher = budgeted(burning(100), budget, Duration.ofSeconds(1));

        for (int i = 0; i < 3; i++) {
            assertThat(hasher.matches("p", "h")).isTrue();
        }

        // Ba request đến liền nhau theo đồng hồ của test: lượt đầu chạy ngay, hai lượt sau chờ tới đúng lịch
        assertThat(sleeps).containsExactly(200 * MS, 200 * MS);
        assertThat(registry.get("diagramio.password_hashing.cpu").functionCounter().count()).isEqualTo(0.3);
        assertThat(registry.get("diagramio.password_hashing.cost").gauge().value()).isEqualTo(0.1);
        assertThat(rejected("cpu").count()).isZero();
        assertThat(hasher.cpuBudgetCores()).isEqualTo(0.5);
        assertThat(active()).isZero();
    }

    @Test
    void aTurnBeyondMaxWaitIsRejectedAtOnceWithTheTimeToTheNextTurn() {
        // 0,1 nhân, mỗi phép băm 100 ms: một lượt mỗi giây
        HashingCpuBudget budget = new HashingCpuBudget(0.1, 1);
        AtomicInteger calls = new AtomicInteger();
        PasswordHasher counting = burning(100);
        BoundedPasswordHasher hasher = budgeted(new PasswordHasher() {
            @Override
            public String hash(String rawPassword) {
                calls.incrementAndGet();
                return counting.hash(rawPassword);
            }

            @Override
            public boolean matches(String rawPassword, String passwordHash) {
                calls.incrementAndGet();
                return counting.matches(rawPassword, passwordHash);
            }
        }, budget, Duration.ofMillis(300));
        hasher.hash("first");

        assertThatThrownBy(() -> hasher.matches("second", "h"))
                .isInstanceOfSatisfying(ServiceUnavailableException.class, e -> {
                    assertThat(e).hasMessage("Too many sign-in requests are being processed, please retry");
                    // Lượt kế tiếp ở giây thứ 1, chờ tối đa 300 ms: thử lại sau 700 ms là vừa
                    assertThat(e.retryAfter()).isEqualTo(Duration.ofMillis(700));
                });

        // Từ chối ngay, không chờ, không băm
        assertThat(sleeps).isEmpty();
        assertThat(calls).hasValue(1);
        assertThat(rejected("cpu").count()).isEqualTo(1.0);
        assertThat(rejected("concurrency").count()).isZero();
    }

    @Test
    void aTurnThatTimesOutInTheBulkheadIsGivenBack() throws Exception {
        HashingCpuBudget budget = new HashingCpuBudget(0.5, 2);   // 200 ms mỗi lượt, 2 lượt liền nhau
        BoundedPasswordHasher hasher = new BoundedPasswordHasher(slow, 1, Duration.ofMillis(100), budget, registry,
                wall::get, cpu::get, nanos -> wall.addAndGet(nanos));
        Future<Boolean> running = pool.submit(() -> hasher.matches("a", "h"));
        slow.awaitRunning(1);

        assertThatThrownBy(() -> hasher.matches("b", "h")).isInstanceOf(ServiceUnavailableException.class);

        assertThat(rejected("concurrency").count()).isEqualTo(1.0);
        // Lượt thứ hai của burst được trả lại: lượt kế tiếp vẫn chạy ngay
        HashingCpuBudget.Reservation next = budget.reserve(wall.get(), 0);
        assertThat(next.admitted()).isTrue();
        assertThat(next.waitNanos()).isZero();
        budget.cancel(next);
        slow.release.countDown();
        assertThat(running.get(5, TimeUnit.SECONDS)).isTrue();
    }

    @Test
    void interruptedWhileWaitingForTheTurnIsRejectedAndGivesTheTurnBack() {
        HashingCpuBudget budget = new HashingCpuBudget(0.5, 1);
        BoundedPasswordHasher hasher = new BoundedPasswordHasher(burning(100), 1, Duration.ofSeconds(1), budget,
                registry, wall::get, cpu::get, nanos -> {
                    throw new InterruptedException();
                });
        hasher.hash("first");

        try {
            assertThatThrownBy(() -> hasher.matches("second", "h")).isInstanceOf(ServiceUnavailableException.class);
            assertThat(Thread.currentThread().isInterrupted()).isTrue();
        } finally {
            Thread.interrupted();
        }
        assertThat(rejected("cpu").count()).isEqualTo(1.0);
        assertThat(registry.get("diagramio.password_hashing.cpu").functionCounter().count()).isEqualTo(0.1);
        // Lượt bị trả lại: lượt kế tiếp vẫn ở 200 ms sau lượt đầu
        assertThat(budget.reserve(wall.get(), Long.MAX_VALUE).waitNanos()).isEqualTo(200 * MS);
    }

    @Test
    void wallTimeStandsInWhenThreadCpuTimeIsUnavailable() {
        HashingCpuBudget budget = new HashingCpuBudget(0.5, 1);
        PasswordHasher eightyMsOfWallTime = new PasswordHasher() {
            @Override
            public String hash(String rawPassword) {
                wall.addAndGet(80 * MS);
                return "h";
            }

            @Override
            public boolean matches(String rawPassword, String passwordHash) {
                return true;
            }
        };
        BoundedPasswordHasher hasher = new BoundedPasswordHasher(eightyMsOfWallTime, 1, Duration.ofSeconds(1), budget,
                registry, wall::get, () -> -1, nanos -> wall.addAndGet(nanos));

        hasher.hash("p");

        assertThat(budget.costNanos()).isEqualTo(80.0 * MS);
        assertThat(registry.get("diagramio.password_hashing.cpu").functionCounter().count()).isEqualTo(0.08);
    }

    @Test
    void withoutABudgetTheCpuOfHashesIsStillCounted() {
        BoundedPasswordHasher hasher = new BoundedPasswordHasher(burning(40), 1, Duration.ofSeconds(1), null, registry,
                wall::get, cpu::get, nanos -> {
                    throw new AssertionError("không có trần CPU thì không bao giờ ngủ");
                });

        hasher.hash("a");
        hasher.matches("b", "h");

        assertThat(registry.get("diagramio.password_hashing.cpu").functionCounter().count()).isEqualTo(0.08);
        assertThat(registry.find("diagramio.password_hashing.cost").gauge()).isNull();
        assertThat(hasher.cpuBudgetCores()).isZero();
    }

    @Test
    void theRealCpuClockMeasuresTheCurrentThread() {
        long before = BoundedPasswordHasher.currentThreadCpuNanos();
        String hash = new BCryptPasswordHasher().hash("secret123");
        long after = BoundedPasswordHasher.currentThreadCpuNanos();

        assertThat(hash).startsWith("$2");
        // HotSpot trên Linux, Windows, macOS đều đo được thời gian CPU của luồng
        assertThat(before).isNotNegative();
        assertThat(after).isGreaterThan(before);
    }

    private Counter rejected(String reason) {
        return registry.get("diagramio.password_hashing.rejected").tag("reason", reason).counter();
    }

    private double active() {
        return registry.get("diagramio.password_hashing.active").gauge().value();
    }

    /** Phép băm giả: chạy tới khi test cho phép, đếm số lần được gọi. */
    private static final class BlockingHasher implements PasswordHasher {

        final CountDownLatch release = new CountDownLatch(1);
        final AtomicInteger calls = new AtomicInteger();

        @Override
        public String hash(String rawPassword) {
            block();
            return "h";
        }

        @Override
        public boolean matches(String rawPassword, String passwordHash) {
            block();
            return true;
        }

        void awaitRunning(int count) throws InterruptedException {
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (calls.get() < count) {
                assertThat(System.nanoTime()).as("%d hashes running", count).isLessThan(deadline);
                Thread.sleep(5);
            }
        }

        private void block() {
            calls.incrementAndGet();
            try {
                release.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }
}
