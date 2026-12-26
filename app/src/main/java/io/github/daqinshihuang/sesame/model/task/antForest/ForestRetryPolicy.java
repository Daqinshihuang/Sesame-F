package io.github.daqinshihuang.sesame.model.task.antForest;

import java.util.concurrent.ThreadLocalRandom;

import io.github.daqinshihuang.sesame.data.PerformanceMode;

/**
 * 蹲点收取「重试策略净化」（优化点：中文脆弱匹配 + 延迟抖动无上限约束）。
 *
 * <p>现有 {@code SmartRetryStrategy} 用 {@code lastError.contains("网络")} 这类中文关键字判断错误类型，
 * 一旦服务端文案改成「网络异常/Network error」或切英文就失效；且 {@code jitter} 用
 * {@code nextLong(-2000,2001)} 可能对短延迟产生负抖动。本类用「错误码归一化 + 关键字兜底」的
 * 方式重写判定，延迟始终有下限和上限，且可被单测覆盖。
 *
 * <p>保持与原有语义一致：网络/临时错误多试、保护类错误不试、最多 3 次、延迟约 10s→30s→60s→180s。
 */
public final class ForestRetryPolicy {

    public static final int MAX_RETRY = 3;
    private static final long[] BASE_DELAY_MS = {10_000L, 30_000L, 60_000L, 180_000L};
    public static final long MAX_DELAY_MS = 240_000L;
    private static final long JITTER_MS = 2_000L;

    private ForestRetryPolicy() {
    }

    /** 错误类别，替代中文字符串 contains 的脆弱匹配。 */
    public enum Kind {
        NETWORK,    // 网络/临时：值得重试
        FREQUENT,   // 频繁/手速：退避加倍，谨慎重试
        PROTECT,    // 保护/封禁：本轮不重试
        UNKNOWN
    }

    /** 归一化错误：优先看破坏性最大的「保护」，再看频繁，再网络。 */
    public static Kind classify(String error) {
        if (error == null || error.isEmpty()) {
            return Kind.UNKNOWN;
        }
        String s = error.toLowerCase();
        if (containsAny(s, "保护", "protect", "封禁", "punish", "限制", "banned")) {
            return Kind.PROTECT;
        }
        if (containsAny(s, "频繁", "手速", "frequent", "too fast", "稍后", "1004")) {
            return Kind.FREQUENT;
        }
        if (containsAny(s, "网络", "network", "临时", "temporary", "timeout", "超时")) {
            return Kind.NETWORK;
        }
        return Kind.UNKNOWN;
    }

    /** 是否继续重试：保护类不试；达到上限不试；频繁类最多 2 次；其余最多 3 次。 */
    public static boolean shouldRetry(int retryCount, String error, long timeToTargetMs) {
        if (PerformanceMode.isAggressiveRetry()) {
            return retryCount < PerformanceMode.retryAttempts(MAX_RETRY) && timeToTargetMs >= 0;
        }
        if (retryCount >= MAX_RETRY || timeToTargetMs < 0) {
            return false;
        }
        Kind kind = classify(error);
        if (kind == Kind.PROTECT) {
            return false;
        }
        if (kind == Kind.FREQUENT) {
            return retryCount < 2;
        }
        return true;
    }

    /** 退避延迟：按类别乘系数，叠加非负抖动，钳制在 [base, MAX_DELAY_MS]。 */
    public static long retryDelayMs(int retryCount, String error) {
        if (PerformanceMode.isCooldownOff()) {
            return 0L;
        }
        int idx = retryCount < 0 ? 0 : Math.min(retryCount, BASE_DELAY_MS.length - 1);
        long base = BASE_DELAY_MS[idx];
        double factor = 1.0d;
        Kind kind = classify(error);
        if (kind == Kind.NETWORK) {
            factor = 2.0d;
        } else if (kind == Kind.FREQUENT) {
            factor = 3.0d;
        }
        long jitter = ThreadLocalRandom.current().nextLong(0, JITTER_MS + 1);
        long delay = (long) (base * factor) + jitter;
        return Math.min(delay, MAX_DELAY_MS);
    }

    private static boolean containsAny(String s, String... keys) {
        for (String k : keys) {
            if (s.contains(k)) {
                return true;
            }
        }
        return false;
    }
}
