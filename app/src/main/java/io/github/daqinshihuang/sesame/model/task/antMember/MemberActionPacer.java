package io.github.daqinshihuang.sesame.model.task.antMember;

import io.github.daqinshihuang.sesame.data.PerformanceMode;

/**
 * 会员（antMember）动作节拍控制器：给会员签到/任务列表/凭证领取/黄金票/芝麻粒/快递等
 * 连续请求加「最小间隔 + 稳定抖动」，并在风控、上限或连续失败时熔断（繁忙计入连续失败，
 * 终态/不支持只跳过单项，不停整轮）。
 *
 * <p>现状问题（antMember/ 模块）：
 * <ul>
 *   <li>主链路固定 {@code TimeUtil.sleep(300/500/1000)}，节奏机械且无抖动，连续失败时仍按原频次空撞；</li>
 *   <li>命中 1009 风控、102 繁忙、600000027 上限后，仅在少数入口做了冷却，循环内部仍可能继续发子请求；</li>
 *   <li>单轮没有请求数量上限，列表较长或异常重试时会把风控窗口拉长。</li>
 * </ul>
 *
 * <p>用法：每轮开始时 {@link #reset()}；发请求前 {@link #canRequest()}；请求结束调
 * {@link #record(MemberResultPolicy.Outcome, long)} 登记结果并驱动熔断；调用方需要等待时用
 * {@link #delayBeforeNext(long)} 计算应睡毫秒数。纯逻辑类，无 Android / Xposed 依赖，线程安全。
 *
 * <p>3.9.1 修订：单项任务碰到 102（SERVER_BUSY）或「不支持 rpc」（UNSUPPORTED）时不再立即熔断整轮，
 * 只跳过这一项继续后面的步骤（102 计连续失败达阈值才熔断，UNSUPPORTED/TERMINAL 不计入），
 * 避免一处接口不支持就把当天剩下所有步骤全部停掉（对齐 v3.8.2 行为）。
 */
public final class MemberActionPacer {

    public enum StopReason {
        /** 未停止。 */
        NONE,
        /** 次数上限已到。 */
        QUOTA_LIMIT,
        /** 命中风控（1009 等）。 */
        RISK_CONTROL,
        /** 服务端繁忙（仅供外部 {@code stop(...)} 手动标记，102 回包不再自动触发）。 */
        SERVER_BUSY,
        /** 终态失败（仅供外部手动标记，参数非法/不支持等回包不再自动触发）。 */
        TERMINAL,
        /** 连续失败达到阈值。 */
        CONSECUTIVE_FAILURES,
        /** 单轮请求预算耗尽。 */
        BUDGET,
        /** 每日分类预算连续打满：剩余步骤只会被瞬间拒绝，提前收尾。 */
        DAILY_BUDGET
    }

    /** 默认最小请求间隔：450ms。 */
    public static final long DEFAULT_MIN_INTERVAL_MS = 250L;
    /** 默认抖动幅度：350ms（稳定伪随机，便于复现测试）。 */
    public static final long DEFAULT_JITTER_MS = 350L;
    /** 默认连续失败熔断阈值。 */
    public static final int DEFAULT_MAX_CONSECUTIVE_FAILURES = 6;
    /** 默认单轮最多请求数（节拍器自带兜底上限）。 */
    public static final int DEFAULT_MAX_PER_ROUND = 80;

    private final int maxPerRound;
    private final long minIntervalMs;
    private final long jitterMs;
    private final int maxConsecutiveFailures;

    private int used;
    private int seq;
    private int consecutiveFailures;
    private long lastAt = Long.MIN_VALUE;
    private StopReason stopReason = StopReason.NONE;

    public MemberActionPacer() {
        this(DEFAULT_MAX_PER_ROUND, DEFAULT_MIN_INTERVAL_MS, DEFAULT_JITTER_MS,
                DEFAULT_MAX_CONSECUTIVE_FAILURES);
    }

    public MemberActionPacer(int maxPerRound, long minIntervalMs, long jitterMs,
                             int maxConsecutiveFailures) {
        this.maxPerRound = Math.max(0, maxPerRound);
        this.minIntervalMs = Math.max(0L, minIntervalMs);
        this.jitterMs = Math.max(0L, jitterMs);
        this.maxConsecutiveFailures = Math.max(1, maxConsecutiveFailures);
    }

    /** 新一轮开始：清空计数、熔断与上次请求时间。 */
    public synchronized void reset() {
        used = 0;
        seq = 0;
        consecutiveFailures = 0;
        lastAt = Long.MIN_VALUE;
        stopReason = StopReason.NONE;
    }

    /**
     * 距下一次请求还应等待多久（毫秒）。首次返回 0；后续按「最小间隔 + 稳定抖动」扣减已过时间。
     * 只计算不修改状态，调用方 sleep 后再发起请求并 {@link #record}。
     */
    public synchronized long delayBeforeNext(long nowMillis) {
        if (PerformanceMode.isCooldownOff()) {
            return 0L;
        }
        if (lastAt == Long.MIN_VALUE) {
            return 0L;
        }
        long nextAllowed = lastAt + intervalFor(seq);
        return Math.max(0L, nextAllowed - nowMillis);
    }

    /** 本次序号的请求间隔（含抖动），供埋点/测试观察。 */
    public synchronized long intervalFor(int sequence) {
        if (PerformanceMode.isCooldownOff()) {
            return 0L;
        }
        long jitter = jitterMs <= 0L ? 0L : Math.floorMod(mix(sequence), jitterMs + 1L);
        return minIntervalMs + jitter;
    }

    private static long mix(int x) {
        long v = x * 1103515245L + 12345L;
        return v ^ (v >>> 17);
    }

    /** 是否还能发起下一次请求：未熔断且未超单轮上限。 */
    public synchronized boolean canRequest() {
        if (PerformanceMode.isUnlimitedBudget()) {
            return true;
        }
        // 轻装上阵只忽略熔断状态，单轮请求预算仍然有效。
        return (PerformanceMode.isCircuitBreakerOff() || stopReason == StopReason.NONE)
                && used < maxPerRound;
    }

    /**
     * 登记一次请求结果：累计使用次数、刷新上次请求时间，并按结果驱动熔断。
     *
     * @return 是否仍可继续（等价于调用后的 {@link #canRequest()}）
     */
    public synchronized boolean record(MemberResultPolicy.Outcome outcome, long nowMillis) {
        if (stopReason != StopReason.NONE) {
            if (!PerformanceMode.isCircuitBreakerOff()) {
                return false;
            }
            // 熔断关闭后继续登记新结果，但不能让上一轮残留原因挡住本次请求。
            stopReason = StopReason.NONE;
        }
        if (!PerformanceMode.isUnlimitedBudget() && used >= maxPerRound) {
            stopReason = StopReason.BUDGET;
            return false;
        }
        used++;
        seq++;
        lastAt = nowMillis;
        if (outcome == null) {
            outcome = MemberResultPolicy.Outcome.UNKNOWN;
        }
        switch (outcome) {
            case SUCCESS:
            case ALREADY_DONE:
                consecutiveFailures = 0;
                break;
            case RISK_CONTROL:
                if (!PerformanceMode.isRiskControlOff()) {
                    stopReason = StopReason.RISK_CONTROL;
                }
                break;
            case QUOTA_LIMIT:
                if (!PerformanceMode.isUnlimitedBudget()) {
                    stopReason = StopReason.QUOTA_LIMIT;
                }
                break;
            case SERVER_BUSY:
                // 102 只算一次软失败：连续达到阈值才熔断，避免一次繁忙就把本轮后续步骤全部停掉
                consecutiveFailures++;
                if (consecutiveFailures >= maxConsecutiveFailures) {
                    stopReason = StopReason.CONSECUTIVE_FAILURES;
                }
                break;
            case TERMINAL:
            case UNSUPPORTED:
                // 参数非法/未开通/不支持 rpc 只跳过当前项：不熔断整轮，也不计入连续失败；
                // 同一 key 的重复由 MemberLoopGuard 的每轮尝试上限兜住，不会死循环
                break;
            case RETRYABLE:
            case UNKNOWN:
            default:
                consecutiveFailures++;
                if (consecutiveFailures >= maxConsecutiveFailures) {
                    stopReason = StopReason.CONSECUTIVE_FAILURES;
                }
                break;
        }
        return canRequest();
    }

    /** 外部手动标记熔断（例如上层已判定当日停止）。 */
    public synchronized void stop(StopReason reason) {
        if (PerformanceMode.isCircuitBreakerOff()
                || (PerformanceMode.isRiskControlOff() && reason == StopReason.RISK_CONTROL)
                || (PerformanceMode.isUnlimitedBudget()
                && (reason == StopReason.BUDGET || reason == StopReason.QUOTA_LIMIT))) {
            return;
        }
        if (stopReason == StopReason.NONE) {
            stopReason = reason == null ? StopReason.NONE : reason;
        }
    }

    public synchronized boolean isStopped() {
        return !PerformanceMode.isCircuitBreakerOff() && stopReason != StopReason.NONE;
    }

    public synchronized StopReason stopReason() {
        return stopReason;
    }

    public synchronized int used() {
        return used;
    }

    public synchronized int consecutiveFailures() {
        return consecutiveFailures;
    }

    public synchronized int maxPerRound() {
        return maxPerRound;
    }
}
