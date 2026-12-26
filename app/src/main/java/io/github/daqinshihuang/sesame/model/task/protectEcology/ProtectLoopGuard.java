package io.github.daqinshihuang.sesame.model.task.protectEcology;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import io.github.daqinshihuang.sesame.data.PerformanceMode;

/**
 * 保护生态「本轮循环守卫」：请求预算 + 单项目尝试上限 + 跨入口去重 + 连续失败熔断。
 *
 * <p>现状问题（ProtectEcology.java）：
 * <ul>
 *   <li>{@code protectTree()} / {@code protectAnimal()} 的 {@code while} 只以服务端回包字段为条件，
 *       没有本地次数上限：一旦服务端 certCount 滞后或 canExchange 持续为 true，
 *       每轮 sleep(300) 之后继续请求，可无限循环；</li>
 *   <li>{@code protectReserve()} 与 {@code protectReserveMinNum()} 同一轮都会遍历保护地，
 *       同一 projectId 可能被两条路径各推一次；</li>
 *   <li>没有任何请求预算，列表项目多时整轮请求数不可控；</li>
 *   <li>连续失败（如未知错误/网络异常）仍然逐项打满，不会早停。</li>
 * </ul>
 *
 * <p>用法：一轮创建一个实例；
 * {@link #claim(String, String)} 取得某项目本轮的唯一处理权（跨入口去重）；
 * 每次真正发请求前 {@link #tryAttempt(String, int)}（可指定该项目本次最多尝试次数）；
 * 拿到结果后 {@link #record(ProtectResultPolicy.Outcome)} 驱动熔断。
 * 触发预算耗尽 / 风控 / 繁忙 / 连续失败后，{@link #stopReason()} 给出原因，后续 tryAttempt 一律返回 false。
 *
 * <p>纯逻辑类，无 Android / Xposed 依赖。
 */
public final class ProtectLoopGuard {

    public enum StopReason {
        /** 未停止。 */
        NONE,
        /** 本轮请求预算耗尽。 */
        BUDGET,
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
    /** 默认单项目尝试上限（未显式指定时）。 */
    public static final int DEFAULT_MAX_ATTEMPTS_PER_ITEM = 3;
    /** 默认连续失败熔断阈值。 */
    public static final int DEFAULT_MAX_CONSECUTIVE_FAILURES = 3;

    private final int roundBudget;
    private final int defaultMaxAttempts;
    private final int maxConsecutiveFailures;

    private int used;
    private final Map<String, Integer> attempts = new LinkedHashMap<>();
    private final Set<String> claimed = new HashSet<>();
    private int consecutiveFailures;
    private int successCount;
    private int failureCount;
    private StopReason stopReason = StopReason.NONE;

    public ProtectLoopGuard() {
        this(DEFAULT_ROUND_BUDGET, DEFAULT_MAX_ATTEMPTS_PER_ITEM, DEFAULT_MAX_CONSECUTIVE_FAILURES);
    }

    public ProtectLoopGuard(int roundBudget, int maxAttemptsPerItem, int maxConsecutiveFailures) {
        this.roundBudget = Math.max(0, roundBudget);
        this.defaultMaxAttempts = Math.max(1, maxAttemptsPerItem);
        this.maxConsecutiveFailures = Math.max(1, maxConsecutiveFailures);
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
     * 取得某项目本轮处理权：同一 (scope,id) 首次返回 true，之后返回 false。
     * 用于两条入口（如 protectReserve / protectReserveMinNum）之间的去重。
     */
    public synchronized boolean claim(String scope, String id) {
        return claimed.add(key(scope, id));
    }

    public synchronized boolean isClaimed(String scope, String id) {
        return claimed.contains(key(scope, id));
    }

    /** 按默认单项目上限尝试一次。 */
    public synchronized boolean tryAttempt(String key) {
        return tryAttempt(key, defaultMaxAttempts);
    }

    /**
     * 尝试一次：检查本轮是否已停、该 key 是否超过 maxAttempts、本轮预算是否耗尽。
     * 通过则消耗 1 次预算并计数，返回 true。
     */
    public synchronized boolean tryAttempt(String key, int maxAttempts) {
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
        if (used >= roundBudget) {
            stopReason = StopReason.BUDGET;
            return false;
        }
        attempts.put(k, done + 1);
        used++;
        return true;
    }

    /** 记录一次请求结果，驱动熔断。null 按 UNKNOWN 处理。 */
    public synchronized void record(ProtectResultPolicy.Outcome o) {
        ProtectResultPolicy.Outcome outcome = o == null ? ProtectResultPolicy.Outcome.UNKNOWN : o;
        if (ProtectResultPolicy.isSuccessLike(outcome)) {
            successCount++;
            consecutiveFailures = 0;
            return;
        }
        failureCount++;
        if (PerformanceMode.isCircuitBreakerOff()) {
            consecutiveFailures++;
            return;
        }
        if (outcome == ProtectResultPolicy.Outcome.RISK_CONTROL) {
            consecutiveFailures++;
            if (stopReason == StopReason.NONE) {
                stopReason = StopReason.RISK_CONTROL;
            }
            return;
        }
        if (outcome == ProtectResultPolicy.Outcome.SERVER_BUSY) {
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
        attempts.clear();
        claimed.clear();
        consecutiveFailures = 0;
        successCount = 0;
        failureCount = 0;
        stopReason = StopReason.NONE;
    }
}
