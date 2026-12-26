package io.github.daqinshihuang.sesame.data;

/**
 * 全局执行强度。配置保存在公共配置文件，所有账号与模块共用，且优先级高于模块自身配置。
 *
 * <p>未勾选总开关时，所有能力判断都为 false，调用方因此完整保留原有行为。
 * 各档位的映射集中在本类，避免模块分别解释档位而出现口径不一致。
 */
public final class PerformanceMode {

    /** 火力全开的主任务轮次下限，保留 1 秒避免无等待循环占满 CPU。 */
    public static final long MIN_MAIN_INTERVAL_MS = 1000L;

    public enum Level {
        STEADY(
                "稳字当头",
                "默认，等价于不开启；保持现行口径——102 连续 3 次才停整轮；不支持 rpc／参数非法／未开通只跳过该项；风控与当日额度上限仍停。"),
        LIGHT(
                "轻装上阵",
                "关闭熔断闸门，isStopped() 不再拦截，单项失败不拖停整轮；风控与接口冷却仍保留。"),
        UNSEALED(
                "解除封印",
                "在轻装上阵基础上关闭风控拦截与接口冷却，包括 RPC 节流、pause()、RequestThrottle 类等待。"),
        FULL(
                "火力全开",
                "在解除封印基础上开放每日/每轮预算、单 key 重试上限和循环预算；主任务间隔取最小值、重试次数提升、请求间隔为 0。\n仅建议测试号使用，主号慎用");

        private final String label;
        private final String description;

        Level(String label, String description) {
            this.label = label;
            this.description = description;
        }

        public String getLabel() {
            return label;
        }

        public String getDescription() {
            return description;
        }

        public int getIndex() {
            return ordinal();
        }

        /** 配置损坏或越界时回退默认档，不能意外放大执行强度。 */
        public static Level fromIndex(int index) {
            Level[] values = values();
            return index >= 0 && index < values.length ? values[index] : STEADY;
        }
    }

    private PerformanceMode() {
    }

    private static State currentState() {
        try {
            AccountSwitchConfig.Snapshot snapshot = AccountSwitchConfig.read();
            return evaluate(snapshot.isPerformanceModeEnabled(),
                    Level.fromIndex(snapshot.getPerformanceModeLevel()));
        } catch (Throwable ignored) {
            // 公共配置不可读时必须回到最保守口径，不能因异常意外关闭保护。
            return new State(false, Level.STEADY);
        }
    }

    /** 纯档位映射单独抽出，便于在没有 Android/文件环境的轻量单测中验证。 */
    static State evaluate(boolean enabled, Level selected) {
        return new State(enabled, selected == null ? Level.STEADY : selected);
    }

    public static boolean isEnabled() {
        return currentState().enabled;
    }

    /** 当前用户选择的档位；即使总开关未勾选也保留选择，便于下次开启继续使用。 */
    public static Level getLevel() {
        return currentState().level;
    }

    public static boolean isCircuitBreakerOff() {
        return currentState().isCircuitBreakerOff();
    }

    public static boolean isRiskControlOff() {
        return currentState().isRiskControlOff();
    }

    public static boolean isCooldownOff() {
        return currentState().isCooldownOff();
    }

    public static boolean isUnlimitedBudget() {
        return currentState().isUnlimitedBudget();
    }

    public static boolean isAggressiveRetry() {
        return currentState().isAggressiveRetry();
    }

    public static boolean isMinInterval() {
        return currentState().isMinInterval();
    }

    /** 火力全开将 RPC 总尝试次数提升为两倍，其余档位原样返回。 */
    public static int retryAttempts(int attempts) {
        if (!isAggressiveRetry()) {
            return attempts;
        }
        int normalized = Math.max(1, attempts);
        return normalized > Integer.MAX_VALUE / 2 ? Integer.MAX_VALUE : normalized * 2;
    }

    /** 一次配置快照内的纯映射；所有判断都必须先检查总开关。 */
    static final class State {
        private final boolean enabled;
        private final Level level;

        private State(boolean enabled, Level level) {
            this.enabled = enabled;
            this.level = level;
        }

        private boolean atLeast(Level required) {
            return enabled && level.ordinal() >= required.ordinal();
        }

        boolean isCircuitBreakerOff() {
            return atLeast(Level.LIGHT);
        }

        boolean isRiskControlOff() {
            return atLeast(Level.UNSEALED);
        }

        boolean isCooldownOff() {
            return atLeast(Level.UNSEALED);
        }

        boolean isUnlimitedBudget() {
            return atLeast(Level.FULL);
        }

        boolean isAggressiveRetry() {
            return atLeast(Level.FULL);
        }

        boolean isMinInterval() {
            return atLeast(Level.FULL);
        }
    }
}
