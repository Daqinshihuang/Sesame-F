package io.github.daqinshihuang.sesame.model.task.antFarm;

import io.github.daqinshihuang.sesame.data.PerformanceMode;

/**
 * 庄园道具 / 任务失败退避策略（纯函数）。
 *
 * <p>现状若干处退避是「固定 sleep」或「固定间隔」：
 * <ul>
 *   <li>加饭卡 311「仍在进食」固定 30 分钟；</li>
 *   <li>家庭分享失败计数 {@code MAX_FAMILY_SHARE_ATTEMPT=3} 但下一轮立刻重试；</li>
 *   <li>加速工具循环固定 {@code TimeUtil.sleep(1000)}。</li>
 * </ul>
 * 固定间隔在服务端抖动时会打空请求；本类给出「指数退避 + 抖动 + 上限」的统一算法，
 * 让失败后越试越慢、且多个账号不会同时重试（去同步）。
 *
 * <p>纯逻辑类，无 Android / Xposed 依赖。
 */
public final class FarmToolBackoff {

    private FarmToolBackoff() {
    }

    /**
     * 指数退避：base * multiplier^attempt，再加 [0, jitter] 的抖动，最后封顶到 cap。
     *
     * @param attempt 从 0 开始的失败次数
     * @param baseMs  首次退避基准
     * @param multiplier 倍数（建议 2.0）
     * @param jitterMs   抖动上界（含 0）
     * @param capMs      退避上限
     * @param seed       抖动随机源（用账号 hash 或时间戳，去同步）
     */
    public static long delayMs(int attempt, long baseMs, double multiplier,
                               long jitterMs, long capMs, long seed) {
        if (PerformanceMode.isCooldownOff()) {
            return 0L;
        }
        if (attempt < 0) {
            attempt = 0;
        }
        double d = baseMs;
        for (int i = 0; i < attempt; i++) {
            d *= multiplier;
            if (d >= capMs) {
                d = capMs;
                break;
            }
        }
        long base = (long) Math.min(d, capMs);
        long jitter = jitterMs > 0 ? Math.abs(seed) % (jitterMs + 1) : 0L;
        long total = base + jitter;
        return Math.min(total, capMs);
    }

    /** 家庭分享专用：3 次尝试，基准 5s、倍数 2、抖动 2s、上限 60s。 */
    public static long familyShareDelayMs(int attempt, long seed) {
        return delayMs(attempt, 5_000L, 2.0d, 2_000L, 60_000L, seed);
    }

    /** 判断某次失败是否还值得继续（未达最大尝试次数）。 */
    public static boolean shouldRetry(int attempt, int maxAttempt) {
        return attempt < PerformanceMode.retryAttempts(maxAttempt);
    }
}
