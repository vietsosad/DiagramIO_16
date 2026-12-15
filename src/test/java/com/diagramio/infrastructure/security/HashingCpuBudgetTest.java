package com.diagramio.infrastructure.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.offset;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class HashingCpuBudgetTest {

    private static final long MS = 1_000_000L;
    private static final long SECOND = 1_000 * MS;
    /** Đồng hồ đơn điệu có thể âm, như System.nanoTime(): lịch không được giả định gốc 0. */
    private static final long T0 = -5 * SECOND;

    @Test
    void allowsABurstThenSpacesHashesByCostOverCores() {
        // 0,5 nhân, giá ban đầu 100 ms: mỗi lượt cách nhau 200 ms; burst 3
        HashingCpuBudget budget = new HashingCpuBudget(0.5, 3);

        for (int i = 0; i < 3; i++) {
            assertThat(budget.reserve(T0, SECOND).waitNanos()).as("lượt %d của burst", i).isZero();
        }
        HashingCpuBudget.Reservation fourth = budget.reserve(T0, SECOND);
        HashingCpuBudget.Reservation fifth = budget.reserve(T0, SECOND);

        assertThat(fourth.admitted()).isTrue();
        assertThat(fourth.waitNanos()).isEqualTo(200 * MS);
        assertThat(fifth.waitNanos()).isEqualTo(400 * MS);
        assertThat(fourth.chargedCostNanos()).isEqualTo(HashingCpuBudget.INITIAL_COST_NANOS);
    }

    @Test
    void rejectsATurnBeyondMaxWaitWithoutMovingTheSchedule() {
        HashingCpuBudget budget = new HashingCpuBudget(0.1, 1);   // một lượt mỗi giây
        budget.reserve(T0, 500 * MS);

        HashingCpuBudget.Reservation tooFar = budget.reserve(T0, 500 * MS);

        assertThat(tooFar.admitted()).isFalse();
        assertThat(tooFar.waitNanos()).isEqualTo(SECOND);
        assertThat(tooFar.retryAfterNanos()).isEqualTo(500 * MS);
        // Thử lại đúng lúc được báo thì có lượt trong maxWait: request bị từ chối không đẩy lịch đi
        HashingCpuBudget.Reservation retried = budget.reserve(T0 + 500 * MS, 500 * MS);
        assertThat(retried.admitted()).isTrue();
        assertThat(retried.waitNanos()).isEqualTo(500 * MS);
    }

    @Test
    void anIdlePeriodRefillsTheBurstButNoMore() {
        HashingCpuBudget budget = new HashingCpuBudget(0.5, 2);   // 200 ms mỗi lượt
        budget.reserve(T0, SECOND);
        budget.reserve(T0, SECOND);

        long later = T0 + 60 * SECOND;
        assertThat(budget.reserve(later, SECOND).waitNanos()).isZero();
        assertThat(budget.reserve(later, SECOND).waitNanos()).isZero();
        assertThat(budget.reserve(later, SECOND).waitNanos()).isEqualTo(200 * MS);
    }

    @Test
    void measuredCostReplacesTheInitialGuessAndCorrectsTheSchedule() {
        HashingCpuBudget budget = new HashingCpuBudget(0.5, 1);
        HashingCpuBudget.Reservation first = budget.reserve(T0, SECOND);

        // Phép băm thật tốn 150 ms thay vì 100 ms đã tính: lượt kế tiếp lùi thêm 50 / 0,5 = 100 ms
        budget.complete(first, 150 * MS);

        assertThat(budget.costNanos()).isEqualTo(150.0 * MS);
        HashingCpuBudget.Reservation next = budget.reserve(T0, SECOND);
        assertThat(next.waitNanos()).isEqualTo(300 * MS);
        assertThat(next.chargedCostNanos()).isEqualTo(150 * MS);
        // Từ lần đo thứ hai: trung bình trượt (trọng số 0,2)
        budget.complete(next, 250 * MS);
        assertThat(budget.costNanos()).isCloseTo(170.0 * MS, offset(1.0));
    }

    @Test
    void cancelGivesTheTurnBack() {
        HashingCpuBudget budget = new HashingCpuBudget(0.5, 1);
        HashingCpuBudget.Reservation first = budget.reserve(T0, SECOND);
        HashingCpuBudget.Reservation second = budget.reserve(T0, SECOND);
        assertThat(second.waitNanos()).isEqualTo(200 * MS);

        budget.cancel(second);

        assertThat(budget.reserve(T0, SECOND).waitNanos()).isEqualTo(200 * MS);
        budget.complete(first, 100 * MS);
    }

    @Test
    void aZeroMeasurementCorrectsTheScheduleButKeepsTheEstimate() {
        HashingCpuBudget budget = new HashingCpuBudget(0.5, 1);
        HashingCpuBudget.Reservation first = budget.reserve(T0, SECOND);

        budget.complete(first, 0);

        assertThat(budget.costNanos()).isEqualTo((double) HashingCpuBudget.INITIAL_COST_NANOS);
        // Lượt đầu không tốn gì: lượt kế tiếp chạy ngay, lượt sau nữa cách 200 ms
        assertThat(budget.reserve(T0, SECOND).waitNanos()).isZero();
        assertThat(budget.reserve(T0, SECOND).waitNanos()).isEqualTo(200 * MS);
    }

    @Test
    void longRunCpuStaysWithinTheBudget() {
        // Mô phỏng một cơn bão: 100 request mỗi giây trong 60 giây, mỗi phép băm tốn 119 ms CPU (Kaggle), trần 0,3
        // nhân. Mỗi request được nhận thì băm đúng lúc tới lượt.
        HashingCpuBudget budget = new HashingCpuBudget(0.3, 3);
        long cost = 119 * MS;
        long cpu = 0;
        int admitted = 0;
        int rejected = 0;
        for (int i = 0; i < 6_000; i++) {
            long now = T0 + i * 10 * MS;
            HashingCpuBudget.Reservation turn = budget.reserve(now, SECOND);
            if (!turn.admitted()) {
                rejected++;
                assertThat(turn.retryAfterNanos()).isPositive();
                continue;
            }
            assertThat(turn.waitNanos()).isLessThanOrEqualTo(SECOND);
            budget.complete(turn, cost);
            cpu += cost;
            admitted++;
        }
        double seconds = 60.0;
        // Trần cộng tối đa burst phép băm
        assertThat(cpu / 1e9).isLessThanOrEqualTo(0.3 * seconds + 3 * 0.119 + 0.3 * 1.0);
        assertThat(cpu / 1e9).isGreaterThan(0.3 * seconds * 0.95);
        assertThat(admitted).isBetween(145, 160);
        assertThat(rejected).isEqualTo(6_000 - admitted);
    }

    @Test
    void manyThreadsNeverGetMoreTurnsThanTheSchedule() throws Exception {
        HashingCpuBudget budget = new HashingCpuBudget(0.5, 2);   // 200 ms mỗi lượt, cùng một thời điểm
        int threads = 16;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<HashingCpuBudget.Reservation>> turns = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            turns.add(pool.submit(() -> {
                start.await();
                return budget.reserve(T0, SECOND);
            }));
        }
        start.countDown();
        List<Long> waits = new ArrayList<>();
        for (Future<HashingCpuBudget.Reservation> f : turns) {
            HashingCpuBudget.Reservation turn = f.get(5, TimeUnit.SECONDS);
            if (turn.admitted()) {
                waits.add(turn.waitNanos());
            }
        }
        pool.shutdownNow();

        // Hai lượt ngay, rồi 200, 400, ..., 1000 ms: 7 lượt trong 1 giây chờ, mỗi lượt một thời điểm khác nhau
        assertThat(waits).containsExactlyInAnyOrder(0L, 0L, 200 * MS, 400 * MS, 600 * MS, 800 * MS, 1000 * MS);
    }

    @Test
    void rejectsInvalidSettingsAndForeignReservations() {
        assertThatThrownBy(() -> new HashingCpuBudget(0, 1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new HashingCpuBudget(Double.NaN, 1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new HashingCpuBudget(0.5, 0)).isInstanceOf(IllegalArgumentException.class);
        HashingCpuBudget budget = new HashingCpuBudget(0.1, 1);
        budget.reserve(T0, 0);
        HashingCpuBudget.Reservation rejected = budget.reserve(T0, 0);
        assertThat(rejected.admitted()).isFalse();
        assertThatThrownBy(() -> budget.complete(rejected, 1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> budget.cancel(rejected)).isInstanceOf(IllegalArgumentException.class);
    }
}
