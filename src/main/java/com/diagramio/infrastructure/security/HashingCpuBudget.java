package com.diagramio.infrastructure.security;

/**
 * Trần CPU trung bình cho phép băm mật khẩu của một instance (QA-R1, ADR-0007 mục 3b): tối đa {@code cores} nhân tính
 * trung bình, kể cả khi bulkhead chỉ cho một phép băm chạy cùng lúc (một phép băm chạy liên tục đã chiếm trọn một nhân).
 *
 * <p>Thuật toán là GCRA, tức token bucket viết theo thời điểm. Mỗi phép băm đặt trước thời điểm được bắt đầu, cách lần
 * trước {@code giá / cores} nano giây; sau một lúc rảnh thì được {@code burst} phép băm liền nhau. Giá là trung bình
 * trượt của thời gian CPU đo được ở các phép băm trước, nên trần tính bằng nhân CPU chứ không bằng số lần mỗi giây: đổi
 * cost của BCrypt hay đổi máy thì tốc độ tự theo. Sau mỗi phép băm, phần chênh giữa giá thật và giá đã tính trước được
 * cộng vào lịch, nên về lâu dài CPU dành cho băm không vượt {@code cores}, cộng thêm {@code burst} phép băm.
 *
 * <p>Đặt chỗ trước thay vì chờ rồi mới thử: nếu thời điểm được bắt đầu đã quá {@code maxWait} thì từ chối ngay, luồng
 * Tomcat không phải ngồi chờ vô ích, và client biết trước phải chờ bao lâu. Lịch không bao giờ dài quá {@code maxWait}
 * cộng một khoảng, vì chỉ request được nhận mới đẩy lịch đi.
 *
 * <p>Mọi thời điểm là giá trị của cùng một đồng hồ đơn điệu (nano giây, như {@link System#nanoTime()}), do bên gọi
 * truyền vào. An toàn khi nhiều luồng cùng dùng.
 */
final class HashingCpuBudget {

    /** Giá dùng trước khi đo được phép băm nào. BCrypt cost 10 tốn 67 ms CPU trên máy dev, 119 ms trên Kaggle. */
    static final long INITIAL_COST_NANOS = 100_000_000L;

    /** Trọng số của lần đo mới trong trung bình trượt của giá. */
    private static final double SMOOTHING = 0.2;

    private final double cores;
    private final int burst;
    private double costNanos = INITIAL_COST_NANOS;
    private boolean measured;
    private boolean scheduled;
    /** Thời điểm lý thuyết của lượt kế tiếp khi băm đều đặn (TAT của GCRA). Chỉ có nghĩa khi {@code scheduled}. */
    private long nextStart;

    HashingCpuBudget(double cores, int burst) {
        if (!(cores > 0) || Double.isInfinite(cores)) {
            throw new IllegalArgumentException("cores must be a positive number: " + cores);
        }
        if (burst < 1) {
            throw new IllegalArgumentException("burst must be at least 1: " + burst);
        }
        this.cores = cores;
        this.burst = burst;
    }

    /**
     * Đặt một lượt băm cho request đến lúc {@code now}. Được nhận thì phải gọi đúng một trong hai {@link #complete} (đã
     * băm) hoặc {@link #cancel} (không băm).
     */
    synchronized Reservation reserve(long now, long maxWaitNanos) {
        long interval = interval();
        long next = scheduled ? nextStart : now;
        long tolerance = (burst - 1) * interval;
        long wait = Math.max(0, next - tolerance - now);
        if (wait > maxWaitNanos) {
            return new Reservation(false, wait, 0, wait - maxWaitNanos);
        }
        nextStart = Math.max(next, now) + interval;
        scheduled = true;
        return new Reservation(true, wait, Math.round(costNanos), 0);
    }

    /**
     * Phép băm đã chạy và tốn {@code cpuNanos}: sửa lịch theo giá thật, cập nhật giá ước tính. Lần đo bằng 0 (đồng hồ
     * CPU thô, hay delegate lỗi ngay) chỉ sửa lịch, không kéo giá ước tính về 0.
     */
    synchronized void complete(Reservation reservation, long cpuNanos) {
        requireAdmitted(reservation);
        long cost = Math.max(0, cpuNanos);
        nextStart += Math.round((cost - reservation.chargedCostNanos()) / cores);
        if (cost > 0) {
            costNanos = measured ? costNanos + SMOOTHING * (cost - costNanos) : cost;
            measured = true;
        }
    }

    /** Lượt đã nhận nhưng không băm (bulkhead đầy, bị ngắt khi chờ): trả lại phần lịch đã giữ. */
    synchronized void cancel(Reservation reservation) {
        requireAdmitted(reservation);
        nextStart -= Math.round(reservation.chargedCostNanos() / cores);
    }

    /** Giá ước tính hiện tại của một phép băm (nano giây CPU). */
    synchronized double costNanos() {
        return costNanos;
    }

    double cores() {
        return cores;
    }

    int burst() {
        return burst;
    }

    private long interval() {
        return Math.round(costNanos / cores);
    }

    private static void requireAdmitted(Reservation reservation) {
        if (!reservation.admitted()) {
            throw new IllegalArgumentException("reservation was rejected");
        }
    }

    /**
     * Kết quả đặt lượt.
     *
     * @param admitted         được băm (sau {@code waitNanos}) hay bị từ chối
     * @param waitNanos        thời gian phải chờ tới lượt
     * @param chargedCostNanos giá đã tính trước vào lịch (chỉ khi được nhận)
     * @param retryAfterNanos  bị từ chối: chờ chừng này thì lượt kế tiếp nằm trong {@code maxWait}, nếu không ai khác
     *                         lấy trước
     */
    record Reservation(boolean admitted, long waitNanos, long chargedCostNanos, long retryAfterNanos) {
    }
}
