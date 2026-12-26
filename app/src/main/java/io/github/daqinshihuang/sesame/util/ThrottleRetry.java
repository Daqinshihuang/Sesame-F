package io.github.daqinshihuang.sesame.util;

import org.json.JSONObject;

import io.github.daqinshihuang.sesame.data.PerformanceMode;

/**
 * 限流/安全校验应答的退避重试。
 *
 * <p>1009 是服务端对**同一设备短时间高频调用**的统一应答，文案有三种：
 * 「人气太旺啦，请稍后再试」（纯限流）、「为了保障您的正常访问，请进行验证后继续」
 * （要求人机校验，由 {@code PuzzleCaptchaHook} 自动过）、「系统繁忙，请稍后再试」（服务端繁忙）。
 * 这三类都不是"功能没开通"，等一会儿再打通常就成功，所以按退避重试处理：
 * 一次失败就整天放弃，等于把偶发限流当成了永久不可用。
 *
 * <p>重试次数与间隔都保守（4s/8s 起步 + 抖动），避免把重试本身变成新的高频来源。
 */
public final class ThrottleRetry {

    /** 原始 RPC 调用：返回接口应答字符串。 */
    public interface RawCall {
        String call() throws Exception;
    }

    /** 默认总尝试次数（含首次）。桥内又有一层重试，两层叠加会放大限流，这里只留一次。 */
    private static final int DEFAULT_ATTEMPTS = 2;
    private static final long BASE_DELAY_MS = 4000L;
    private static final long MAX_DELAY_MS = 20000L;

    private ThrottleRetry() {
    }

    /** 应答是否属于服务端限制（1009 限流/验证、102 繁忙、400000040）：这类错误不重试，交给 ServerGuard 降频。 */
    public static boolean isThrottled(JSONObject jo) {
        return ServerGuard.isNoise(jo);
    }

    /** 带退避重试的调用；返回最后一次应答（可能仍是限流），解析失败返回 null。 */
    public static JSONObject call(String label, RawCall rpc) {
        return call(label, rpc, DEFAULT_ATTEMPTS);
    }

    /**
     * @param attempts 总尝试次数（含首次），&lt;=1 表示不重试
     */
    public static JSONObject call(String label, RawCall rpc, int attempts) {
        int total = PerformanceMode.retryAttempts(Math.max(attempts, 1));
        JSONObject last = null;
        for (int attempt = 1; attempt <= total; attempt++) {
            // 全局限停期间不再发请求：直接放弃，避免把限流拖成风控
            if (ServerGuard.isSuspended()) {
                Log.i(label, "限流⏳" + ServerGuard.suspendTip() + "，不再重试");
                return last;
            }
            try {
                String response = rpc.call();
                // 接口冷却/离线时桥入口直接返回 null：不是异常，也不再重试
                if (response == null || response.trim().isEmpty()) {
                    return null;
                }
                JSONObject jo = new JSONObject(response);
                ServerGuard.Kind kind = ServerGuard.classify(jo);
                if (kind == ServerGuard.Kind.NONE) {
                    if (attempt > 1) {
                        Log.i(label, "限流⏳第" + attempt + "次尝试已通过");
                    }
                    return jo;
                }
                last = jo;
                if (!PerformanceMode.isRiskControlOff()) {
                    // 400000040/系统繁忙/验证类重试没有意义：只有纯限流值得退避一次
                    if (kind != ServerGuard.Kind.THROTTLE) {
                        return last;
                    }
                    // 验证类会把全局限停窗口拉到 30 分钟，重试没有意义
                    if (ServerGuard.isSuspended()) {
                        return last;
                    }
                }
            } catch (TaskCancelledException e) {
                // 代际作废 / 服务端限停都在 RPC 入口抛出，不能当普通异常吞掉
                throw e;
            } catch (Throwable t) {
                Log.i(label, "限流重试异常[" + t.getClass().getSimpleName() + "]: " + t.getMessage());
            }
            if (attempt < total) {
                long delay = PerformanceMode.isCooldownOff() ? 0L
                        : Math.min(BASE_DELAY_MS << (attempt - 1), MAX_DELAY_MS)
                        + RandomUtil.nextInt(0, 1500);
                Log.i(label, "限流⏳第" + attempt + "/" + total + "次被拦，"
                        + (delay > 0L ? (delay / 1000) + "s 后重试" : "立即重试"));
                TimeUtil.sleep(delay);
            }
        }
        if (last != null) {
            Log.i(label, "限流⏳" + total + "次尝试仍被拦，本轮放弃（下一轮再试）");
        }
        return last;
    }
}

