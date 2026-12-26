package io.github.daqinshihuang.sesame.model.task.antMember;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import io.github.daqinshihuang.sesame.data.PerformanceMode;

/**
 * 会员（antMember）单轮循环守卫：轮内请求预算 + 单 key 尝试上限 + 轮内去重 +
 * 无进展熔断 + 连续失败/风控/上限熔断（繁忙计入连续失败，终态/不支持只跳过单项）。
 *
 * <p>现状问题（antMember/ 模块）：
 * <ul>
 *   <li>任务列表（signPageTaskList / queryAllStatusTaskList）与广告任务逐条执行，
 *       同一条任务可能同时出现在多个列表里，轮内会重复 apply/execute；</li>
 *   <li>浏览任务循环只受列表长度约束，列表异常重复或服务端反复下发时没有单轮请求上限；</li>
 *   <li>我的快递（RecommendTask / OrdinaryTask）逐条 trigger，同一 taskId 重跑无去重；</li>
 *   <li>芝麻信用/黄金票循环仅靠当日布尔标记，轮内重复提交没有统一守卫。</li>
 * </ul>
 *
 * <p>用法：每轮 {@link #beginRound()}；发请求前 {@link #tryRequest()} 或
 * {@link #tryRequest(String, int)}；跨列表去重用 {@link #claim(String, String)}；
 * 拿到结果调 {@link #record(MemberResultPolicy.Outcome)} 驱动熔断；
 * 轮末用 {@link #noteIteration(String)} 传入本轮摘要做「无进展检测」。
 * 纯逻辑类，无 Android / Xposed 依赖，线程安全。
 *
 * <p>3.9.1 修订：与 {@link MemberActionPacer} 保持一致——102（SERVER_BUSY）只计入连续失败
 * 达阈值才熔断，「不支持 rpc」（UNSUPPORTED）与终态（TERMINAL）不熔断整轮也不计失败，
 * 否则一项接口不支持会把整轮后面的步骤全部停掉。
 */
public final class MemberLoopGuard {

    public enum StopReason {
        /** 未停止。 */
        NONE,
        /** 本轮请求预算耗尽。 */
        BUDGET,
        /** 单 key 尝试次数达到上限。 */
        KEY_ATTEMPTS,
        /** 连续多轮摘要无变化，判定无进展。 */
        NO_PROGRESS,
        /** 次数上限已到。 */
        QUOTA_LIMIT,
        /** 命中风控（1009 等）。 */
        RISK_CONTROL,
        /** 服务端繁忙（仅供外部 {@code stop(...)} 手动标记，102 回包不再自动触发）。 */
        SERVER_BUSY,
        /** 终态失败（仅供外部手动标记，参数非法/不支持等回包不再自动触发）。 */
        TERMINAL,
        /** 连续失败达到阈值。 */
        CONSECUTIVE_FAILURES
    }

    /** 默认单轮请求预算。 */
    public static final int DEFAULT_ROUND_BUDGET = 60;
    /** 默认外层最大轮次/页数。 */
    public static final int DEFAULT_MAX_ROUNDS = 12;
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
    private int repeatCount;
    private String lastSignature = "";
    private final Map<String, Integer> attempts = new LinkedHashMap<>();
    private final Set<String> claimed = new HashSet<>();
    private StopReason stopReason = StopReason.NONE;

    public MemberLoopGuard() {
        this(DEFAULT_ROUND_BUDGET, DEFAULT_MAX_ROUNDS, DEFAULT_MAX_ATTEMPTS_PER_KEY,
                DEFAULT_MAX_CONSECUTIVE_FAILURES, DEFAULT_MAX_REPEAT_SIGNATURES);
    }

    public MemberLoopGuard(int roundBudget, int maxRounds, int maxConsecutiveFailures) {
        this(roundBudget, maxRounds, DEFAULT_MAX_ATTEMPTS_PER_KEY, maxConsecutiveFailures,
                DEFAULT_MAX_REPEAT_SIGNATURES);
    }

    public MemberLoopGuard(int roundBudget, int maxRounds, int defaultMaxAttempts,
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

    /** 新的一轮开始：清空计数、尝试表、去重集合与熔断状态。 */
    public synchronized void beginRound() {
        used = 0;
        rounds = 0;
        consecutiveFailures = 0;
        repeatCount = 0;
        lastSignature = "";
        attempts.clear();
        claimed.clear();
        stopReason = StopReason.NONE;
    }

    /** 是否还能继续发请求：未熔断、未超预算。 */
    public synchronized boolean canRequest() {
        if (PerformanceMode.isUnlimitedBudget()) {
            return true;
        }
        return (PerformanceMode.isCircuitBreakerOff() || stopReason == StopReason.NONE)
                && used < roundBudget;
    }

    /** 占用一次轮内请求预算。 */
    public synchronized boolean tryRequest() {
        if (PerformanceMode.isUnlimitedBudget()) {
            return true;
        }
        if (!canRequest()) {
            if (stopReason == StopReason.NONE) {
                stopReason = StopReason.BUDGET;
            }
            return false;
        }
        used++;
        return true;
    }

    /** 按 key 限制尝试次数（默认 {@link #DEFAULT_MAX_ATTEMPTS_PER_KEY}），同时计入轮内预算。 */
    public synchronized boolean tryRequest(String scope, String id) {
        return tryRequest(scope, id, defaultMaxAttempts);
    }

    /** 按 key 限制尝试次数，同时计入轮内预算；超限返回 false 并标记 KEY_ATTEMPTS。 */
    public synchronized boolean tryRequest(String scope, String id, int maxAttempts) {
        // 火力全开同时放开轮内预算与单 key 上限，且不再累积无限增长的尝试表。
        if (PerformanceMode.isUnlimitedBudget()) {
            return true;
        }
        if (!canRequest()) {
            if (stopReason == StopReason.NONE) {
                stopReason = StopReason.BUDGET;
            }
            return false;
        }
        String k = key(scope, id);
        int current = attempts.containsKey(k) ? attempts.get(k) : 0;
        int limit = Math.max(1, maxAttempts);
        if (current >= limit) {
            stopReason = StopReason.KEY_ATTEMPTS;
            return false;
        }
        attempts.put(k, current + 1);
        used++;
        return true;
    }

    /** 跨列表去重：同一 scope+id 本轮只允许处理一次。 */
    public synchronized boolean claim(String scope, String id) {
        return claimed.add(key(scope, id));
    }

    /** 该 key 本轮是否已被处理过。 */
    public synchronized boolean isClaimed(String scope, String id) {
        return claimed.contains(key(scope, id));
    }

    /** 试图进入下一轮/下一页；超过最大轮次返回 false。 */
    public synchronized boolean tryNextRound() {
        if (PerformanceMode.isUnlimitedBudget()) {
            return true;
        }
        if (stopReason != StopReason.NONE && !PerformanceMode.isCircuitBreakerOff()) {
            return false;
        }
        if (rounds >= maxRounds) {
            return false;
        }
        rounds++;
        return true;
    }

    /**
     * 登记一次请求结果并驱动熔断。
     *
     * @return 是否仍可继续（等价于调用后的 {@link #canRequest()}）
     */
    public synchronized boolean record(MemberResultPolicy.Outcome outcome) {
        if (stopReason != StopReason.NONE) {
            if (!PerformanceMode.isCircuitBreakerOff()) {
                return false;
            }
            stopReason = StopReason.NONE;
        }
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
                // 102 只算一次软失败：连续达到阈值才熔断，单项繁忙不应停掉整轮后续步骤
                consecutiveFailures++;
                if (consecutiveFailures >= maxConsecutiveFailures) {
                    stopReason = StopReason.CONSECUTIVE_FAILURES;
                }
                break;
            case TERMINAL:
            case UNSUPPORTED:
                // 参数非法/未开通/不支持 rpc 只跳过当前项：不熔断整轮、也不计入连续失败；
                // 同一 key 的重复由本守卫的每轮尝试上限（KEY_ATTEMPTS）兜住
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

    /**
     * 轮末登记本轮摘要：与上轮完全相同连续出现达到阈值即判无进展。
     *
     * @return false 表示已判定无进展（或已熔断），调用方应停止继续迭代
     */
    public synchronized boolean noteIteration(String signature) {
        // 无进展检测也是循环熔断；轻装上阵起不再让它拖停整轮。
        if (PerformanceMode.isCircuitBreakerOff()) {
            return true;
        }
        if (stopReason != StopReason.NONE) {
            return false;
        }
        String sig = norm(signature, "");
        if (!sig.isEmpty() && sig.equals(lastSignature)) {
            repeatCount++;
            if (repeatCount + 1 >= maxRepeatSignatures) {
                stopReason = StopReason.NO_PROGRESS;
                return false;
            }
        } else {
            repeatCount = 0;
        }
        lastSignature = sig;
        return true;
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

    public synchronized int rounds() {
        return rounds;
    }

    public synchronized int attempts(String scope, String id) {
        Integer v = attempts.get(key(scope, id));
        return v == null ? 0 : v;
    }

    public synchronized int consecutiveFailures() {
        return consecutiveFailures;
    }

    public synchronized int roundBudget() {
        return roundBudget;
    }

    public synchronized void stop(StopReason reason) {
        if (PerformanceMode.isCircuitBreakerOff()) {
            return;
        }
        if (stopReason == StopReason.NONE) {
            stopReason = reason == null ? StopReason.NONE : reason;
        }
    }
}
