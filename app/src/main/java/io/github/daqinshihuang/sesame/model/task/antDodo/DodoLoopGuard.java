package io.github.daqinshihuang.sesame.model.task.antDodo;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import io.github.daqinshihuang.sesame.data.PerformanceMode;

/**
 * 神奇物种「本轮循环守卫」：轮次上限 + 请求预算 + 单 key 尝试上限 + 跨入口去重 +
 * 无进展熔断 + 连续失败/风控/繁忙熔断。
 *
 * <p>现状问题（AntDodo.java）：
 * <ul>
 *   <li>{@code propList()} 是带标签的 {@code do { ... } while (true)}：只要某个道具
 *       {@code holdsNum > 1} 就 {@code continue th} 重新拉整份道具列表再消耗，
 *       <b>没有轮次上限、没有请求预算、没有无进展检测</b>，服务端 holdsNum 不下降时会死循环刷接口；</li>
 *   <li>{@code usePropUniversalCard} / {@code generateBookMedal} / {@code giftToFriend} 的分页
 *       {@code do-while} 只依赖 {@code hasMore}，漫游字段异常时无上限；</li>
 *   <li>{@code generateBookMedal} 内层失败只 {@code break} 内层 for，外层仍继续翻页；</li>
 *   <li>连续失败没有早停。</li>
 * </ul>
 *
 * <p>用法：一轮创建一个实例；
 * {@link #beginRound()} 控制外层重试轮次（如 propList 的整表重拉），超上限自停；
 * 每次发请求前 {@link #tryRequest()}（或 {@link #tryRequest(String, int)} 带单 key 尝试上限）；
 * {@link #claim(String, String)} 跨入口去重；拿到结果 {@link #record(DodoResultPolicy.Outcome)} 驱动熔断；
 * 每轮结束用 {@link #noteIteration(String)} 传入本轮摘要做「无进展检测」。
 *
 * <p>纯逻辑类，无 Android / Xposed 依赖。
 */
public final class DodoLoopGuard {

    public enum StopReason {
        /** 未停止。 */
        NONE,
        /** 本轮请求预算耗尽。 */
        BUDGET,
        /** 外层轮次达到上限。 */
        MAX_ROUNDS,
        /** 连续多轮摘要无变化，判定无进展。 */
        NO_PROGRESS,
        /** 命中风控（1009 等）。 */
        RISK_CONTROL,
        /** 服务端繁忙（102 等）。 */
        SERVER_BUSY,
        /** 连续失败达到阈值。 */
        CONSECUTIVE_FAILURES,
        /** 外部手动停止。 */
        MANUAL
    }

    /** 默认单轮请求预算（含查询与执行请求）。 */
    public static final int DEFAULT_ROUND_BUDGET = 80;
    /** 默认外层最大轮次（propList 整表重拉 / 分页上限）。 */
    public static final int DEFAULT_MAX_ROUNDS = 8;
    /** 默认单 key 尝试上限。 */
    public static final int DEFAULT_MAX_ATTEMPTS_PER_KEY = 3;
    /** 默认连续失败熔断阈值。 */
    public static final int DEFAULT_MAX_CONSECUTIVE_FAILURES = 3;
    /** 默认相同摘要连续出现多少次判定无进展。 */
    public static final int DEFAULT_MAX_REPEAT_SIGNATURES = 3;

    private final int roundBudget;
    private final int maxRounds;
    private final int defaultMaxAttempts;
    private final int maxConsecutiveFailures;
    private final int maxRepeatSignatures;

    private int used;
    private int rounds;
    private int consecutiveFailures;
    private int successCount;
    private int failureCount;
    private int repeatCount;
    private String lastSignature = "";
    private final Map<String, Integer> attempts = new LinkedHashMap<>();
    private final Set<String> claimed = new HashSet<>();
    private StopReason stopReason = StopReason.NONE;

    public DodoLoopGuard() {
        this(DEFAULT_ROUND_BUDGET, DEFAULT_MAX_ROUNDS, DEFAULT_MAX_ATTEMPTS_PER_KEY,
                DEFAULT_MAX_CONSECUTIVE_FAILURES, DEFAULT_MAX_REPEAT_SIGNATURES);
    }

    public DodoLoopGuard(int roundBudget, int maxRounds, int maxConsecutiveFailures) {
        this(roundBudget, maxRounds, DEFAULT_MAX_ATTEMPTS_PER_KEY, maxConsecutiveFailures,
                DEFAULT_MAX_REPEAT_SIGNATURES);
    }

    public DodoLoopGuard(int roundBudget, int maxRounds, int defaultMaxAttempts,
                         int maxConsecutiveFailures, int maxRepeatSignatures) {
        this.roundBudget = Math.max(0, roundBudget);
        this.maxRounds = Math.max(1, maxRounds);
        this.defaultMaxAttempts = Math.max(1, defaultMaxAttempts);
        this.maxConsecutiveFailures = Math.max(1, maxConsecutiveFailures);
        this.maxRepeatSignatures = Math.max(1, maxRepeatSignatures);
    }

    private static String norm(String s, String fallback) {
        if (s == null) {
            return fallback;
        }
        String t = s.trim();
        return t.isEmpty() ? fallback : t;
    }

    private static String key(String scope, String id) {
        return norm(scope, "default") + ":" + norm(id, "0");
    }

    /**
     * 开始新一轮（如 propList 整表重拉、分页下一页）。
     * 已熔断或超过最大轮次返回 false。
     */
    public synchronized boolean beginRound() {
        if (PerformanceMode.isUnlimitedBudget()) {
            return true;
        }
        if (stopReason != StopReason.NONE) {
            if (!PerformanceMode.isCircuitBreakerOff()) {
                return false;
            }
            stopReason = StopReason.NONE;
        }
        if (rounds >= maxRounds) {
            stopReason = StopReason.MAX_ROUNDS;
            return false;
        }
        rounds++;
        return true;
    }

    /** 消耗一次请求预算；已熔断或预算耗尽返回 false。 */
    public synchronized boolean tryRequest() {
        if (PerformanceMode.isUnlimitedBudget()) {
            return true;
        }
        if (stopReason != StopReason.NONE) {
            if (!PerformanceMode.isCircuitBreakerOff()) {
                return false;
            }
            stopReason = StopReason.NONE;
        }
        if (used >= roundBudget) {
            stopReason = StopReason.BUDGET;
            return false;
        }
        used++;
        return true;
    }

    /** 带单 key 尝试上限的请求：同一 key 超过 {@code maxAttempts} 次返回 false。 */
    public synchronized boolean tryRequest(String key, int maxAttempts) {
        if (PerformanceMode.isUnlimitedBudget()) {
            return true;
        }
        if (stopReason != StopReason.NONE) {
            if (!PerformanceMode.isCircuitBreakerOff()) {
                return false;
            }
            stopReason = StopReason.NONE;
        }
        if (maxAttempts <= 0) {
            return false;
        }
        String k = norm(key, "default");
        int done = attempts.containsKey(k) ? attempts.get(k) : 0;
        if (done >= maxAttempts) {
            return false;
        }
        if (!tryRequest()) {
            return false;
        }
        attempts.put(k, done + 1);
        return true;
    }

    /** 按默认单 key 上限尝试一次。 */
    public synchronized boolean tryRequest(String key) {
        return tryRequest(key, defaultMaxAttempts);
    }

    /** 取得某 (scope,id) 本轮唯一处理权：首次 true，之后 false。 */
    public synchronized boolean claim(String scope, String id) {
        return claimed.add(key(scope, id));
    }

    public synchronized boolean isClaimed(String scope, String id) {
        return claimed.contains(key(scope, id));
    }

    /** 记录一次请求结果，驱动熔断。null 按 UNKNOWN 处理。 */
    public synchronized void record(DodoResultPolicy.Outcome o) {
        DodoResultPolicy.Outcome outcome = o == null ? DodoResultPolicy.Outcome.UNKNOWN : o;
        if (DodoResultPolicy.isSuccessLike(outcome)) {
            successCount++;
            consecutiveFailures = 0;
            return;
        }
        failureCount++;
        if (PerformanceMode.isCircuitBreakerOff()) {
            consecutiveFailures++;
            return;
        }
        if (outcome == DodoResultPolicy.Outcome.RISK_CONTROL) {
            consecutiveFailures++;
            if (stopReason == StopReason.NONE) {
                stopReason = StopReason.RISK_CONTROL;
            }
            return;
        }
        if (outcome == DodoResultPolicy.Outcome.SERVER_BUSY) {
            consecutiveFailures++;
            if (stopReason == StopReason.NONE) {
                stopReason = StopReason.SERVER_BUSY;
            }
            return;
        }
        consecutiveFailures++;
        if (consecutiveFailures >= maxConsecutiveFailures && stopReason == StopReason.NONE) {
            stopReason = StopReason.CONSECUTIVE_FAILURES;
        }
    }

    /**
     * 记录本轮摘要并做无进展检测：相同摘要连续出现 {@code maxRepeatSignatures} 次则熔断。
     * 返回是否仍可继续。
     */
    public synchronized boolean noteIteration(String signature) {
        if (PerformanceMode.isCircuitBreakerOff()) {
            return true;
        }
        String sig = signature == null ? "" : signature;
        if (sig.equals(lastSignature)) {
            repeatCount++;
        } else {
            lastSignature = sig;
            repeatCount = 1;
        }
        if (repeatCount >= maxRepeatSignatures && stopReason == StopReason.NONE) {
            stopReason = StopReason.NO_PROGRESS;
        }
        return stopReason == StopReason.NONE;
    }

    /** 手动停止本轮。 */
    public synchronized void stop() {
        if (PerformanceMode.isCircuitBreakerOff()) {
            return;
        }
        if (stopReason == StopReason.NONE) {
            stopReason = StopReason.MANUAL;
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

    public synchronized int remainingBudget() {
        return Math.max(0, roundBudget - used);
    }

    public synchronized int roundBudget() {
        return roundBudget;
    }

    public synchronized int rounds() {
        return rounds;
    }

    public synchronized int maxRounds() {
        return maxRounds;
    }

    public synchronized int attempts(String key) {
        Integer v = attempts.get(norm(key, "default"));
        return v == null ? 0 : v;
    }

    public synchronized int consecutiveFailures() {
        return consecutiveFailures;
    }

    public synchronized int successCount() {
        return successCount;
    }

    public synchronized int failureCount() {
        return failureCount;
    }

    /** 重置回一轮开始的状态（复用同一实例跑下一轮时调用）。 */
    public synchronized void resetRound() {
        used = 0;
        rounds = 0;
        consecutiveFailures = 0;
        successCount = 0;
        failureCount = 0;
        repeatCount = 0;
        lastSignature = "";
        attempts.clear();
        claimed.clear();
        stopReason = StopReason.NONE;
    }
}
