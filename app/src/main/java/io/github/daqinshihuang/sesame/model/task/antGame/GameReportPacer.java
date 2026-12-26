package io.github.daqinshihuang.sesame.model.task.antGame;

import java.util.HashMap;
import java.util.Map;
import java.util.Random;

import io.github.daqinshihuang.sesame.data.PerformanceMode;

/**
 * 游戏上报节奏与熔断：按 appId 隔离的连续失败熔断 + 稳定随机间隔。
 *
 * <p>现状问题（antGame/ 模块）：
 * <ul>
 *   <li>{@code GameTask.report / reportSync} 与 {@code GameSpecPlayer.reportSync}
 *       只在上报成功后的固定 {@code Thread.sleep(new Random().nextInt(2001) + 1000)}
 *       处等待，没有全局失败记忆：同一个小游戏服务端挂了/风控页后，
 *       每轮任务仍会继续登录+上报，白白消耗外部请求（且每次都等满超时）；</li>
 *   <li>循环内每次 {@code new Random()} 新建随机源，增加对象分配；</li>
 *   <li>失败后没有「半开试探」概念：要么永远重试，要么永远放弃。</li>
 * </ul>
 *
 * <p>本类按 appId 记录连续失败：达到阈值（默认 3）后熔断，冷却期内
 * {@link #allows(String, long)} 返回 false；冷却结束只放行一次半开试探，
 * 成功即恢复、失败立即重新熔断。纯逻辑类，无 Android / Xposed 依赖，线程安全。
 */
public final class GameReportPacer {

    /** 连续失败达到该次数即熔断。 */
    public static final int DEFAULT_FAIL_THRESHOLD = 3;
    /** 熔断冷却时长。 */
    public static final long DEFAULT_COOLDOWN_MS = 120_000L;

    private static final class State {
        int consecutiveFailures;
        long openUntil;
        boolean probing;
    }

    private final int failThreshold;
    private final long cooldownMs;
    private final Map<String, State> states = new HashMap<>();

    public GameReportPacer() {
        this(DEFAULT_FAIL_THRESHOLD, DEFAULT_COOLDOWN_MS);
    }

    public GameReportPacer(int failThreshold, long cooldownMs) {
        this.failThreshold = Math.max(1, failThreshold);
        this.cooldownMs = Math.max(0L, cooldownMs);
    }

    /**
     * 当前是否允许向该 appId 发起一次上报。
     * 熔断冷却中返回 false；冷却结束后的首次调用返回 true（半开试探），
     * 在 {@link #record} 回来之前不再放行第二个并发请求。
     */
    public synchronized boolean allows(String appId, long nowMillis) {
        if (PerformanceMode.isCircuitBreakerOff()) {
            return true;
        }
        State s = states.get(norm(appId));
        if (s == null || s.openUntil <= 0L) {
            return true;
        }
        if (nowMillis < s.openUntil) {
            return false;
        }
        if (s.probing) {
            return false;
        }
        s.probing = true;
        return true;
    }

    /**
     * 记录一次上报结果：成功清零失败计数并解除熔断；
     * 失败累计，达到阈值熔断；半开试探失败则直接重新熔断整个冷却期。
     */
    public synchronized void record(String appId, GameReportResultPolicy.Outcome outcome, long nowMillis) {
        String id = norm(appId);
        State s = states.get(id);
        if (outcome == GameReportResultPolicy.Outcome.SUCCESS) {
            if (s != null) {
                s.consecutiveFailures = 0;
                s.openUntil = 0L;
                s.probing = false;
            }
            return;
        }
        if (s == null) {
            s = new State();
            states.put(id, s);
        }
        boolean halfOpen = s.openUntil > 0L && nowMillis >= s.openUntil;
        if (PerformanceMode.isCircuitBreakerOff()) {
            s.consecutiveFailures++;
            s.probing = false;
            s.openUntil = 0L;
            return;
        }
        if (halfOpen) {
            // 半开试探失败：无需重新累计到阈值，直接进入下一轮冷却
            s.probing = false;
            s.consecutiveFailures = Math.max(failThreshold, s.consecutiveFailures + 1);
            s.openUntil = nowMillis + cooldownMs;
            return;
        }
        s.consecutiveFailures++;
        s.probing = false;
        if (s.consecutiveFailures >= failThreshold) {
            s.openUntil = nowMillis + cooldownMs;
        }
    }

    /** 当前是否处于熔断期（冷却中）。 */
    public synchronized boolean isOpen(String appId, long nowMillis) {
        if (PerformanceMode.isCircuitBreakerOff()) {
            return false;
        }
        State s = states.get(norm(appId));
        return s != null && s.openUntil > nowMillis;
    }

    /** 连续失败次数（调试/单测用）。 */
    public synchronized int consecutiveFailures(String appId) {
        State s = states.get(norm(appId));
        return s == null ? 0 : s.consecutiveFailures;
    }

    /** 清除单个 appId 的熔断状态（账号切换/配置变化时调用）。 */
    public synchronized void reset(String appId) {
        states.remove(norm(appId));
    }

    /** 清除全部熔断状态。 */
    public synchronized void resetAll() {
        states.clear();
    }

    /** 在 [minMs, maxMs] 区间内生成随机等待时长（含端点），替代循环内 new Random()。 */
    public static long randomDelayMs(Random random, int minMs, int maxMs) {
        if (PerformanceMode.isCooldownOff()) {
            return 0L;
        }
        int lo = Math.max(0, minMs);
        int hi = Math.max(lo, maxMs);
        if (hi <= lo) {
            return lo;
        }
        int span = hi - lo + 1;
        int r = random == null ? (int) (Math.random() * span) : random.nextInt(span);
        return (long) lo + r;
    }

    private static String norm(String v) {
        return v == null ? "" : v.trim();
    }
}
