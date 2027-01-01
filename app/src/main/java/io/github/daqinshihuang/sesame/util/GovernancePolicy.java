package io.github.daqinshihuang.sesame.util;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/**
 * 请求治理分层策略（纯逻辑、无 Android 依赖）。
 *
 * <p>3.9.0 引入的统一请求治理把「防刷」与「必需业务」混在同一套每日预算里，
 * 好友多、轮次密时领奖和收取主链路先被限额打满，用户看到的就是「不领能量 / 不领奖励」。
 * 这里把动作分成两类：
 * <ul>
 *   <li><b>必需动作</b>（收能量主链路、任务领奖）：不占普通探索额度，单独按更高倍率计数，
 *       仍受节拍、风控熔断与单轮上限约束；</li>
 *   <li><b>可选探索</b>（道具、游戏、逛一逛、上报等）：保持原每日预算，防止重复空撞。</li>
 * </ul>
 */
public final class GovernancePolicy {

    /** 必需分类的默认额度倍率：3 倍，避免领奖被前两轮耗尽，同时保留防刷上限。 */
    public static final int ESSENTIAL_MULTIPLIER = 3;
    /** 用户可在设置页选择的每日请求上限倍率档位（百分比）。 */
    public static final int[] BUDGET_SCALE_OPTIONS = {100, 150, 200, 300};
    /** 全局额度倍率上限，防止填写过大值造成溢出或失控。 */
    public static final int MAX_BUDGET_SCALE_PERCENT = 500;
    private static volatile int budgetScalePercent = 100;

    /**
     * 必需分类（与 MemberActionBudget.CAT_* 对齐；直接写字符串避免循环依赖）。
     * <ul>
     *   <li>sesame.claim / cert.receive / game.prize / gold.collect：各类领奖；</li>
     *   <li>forest.collect / forest.task：森林收取与任务领奖。</li>
     * </ul>
     */
    private static final Set<String> ESSENTIAL_CATEGORIES = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "sesame.claim", "cert.receive", "game.prize", "gold.collect",
            "forest.collect", "forest.task"
    )));

    /** 治理层拦截原因，供诊断聚合与用户可见提示。 */
    public enum Reason {
        BUDGET("今日预算"),
        ROUND_LIMIT("单轮上限"),
        KEY_ATTEMPTS("同项尝试上限"),
        CIRCUIT_BREAK("熔断暂停"),
        SERVER_PAUSE("服务端暂停"),
        WHITELIST("接口未授权");

        private final String label;

        Reason(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    private GovernancePolicy() {
    }

    public static boolean isEssential(String category) {
        return category != null && ESSENTIAL_CATEGORIES.contains(category.trim());
    }

    /** 当前全局每日请求上限倍率（百分比，默认 100）。 */
    public static int budgetScalePercent() {
        return budgetScalePercent;
    }

    /** 设置全局每日请求上限倍率；非法值或不高于 0 恢复默认 100%。 */
    public static void setBudgetScalePercent(int percent) {
        budgetScalePercent = percent <= 0 ? 100 : Math.min(percent, MAX_BUDGET_SCALE_PERCENT);
    }

    /** 计算某分类实际生效的每日额度：必需动作放大 + 全局倍率；用户显式覆盖优先。 */
    public static int effectiveLimit(String category, Integer base, Integer override) {
        if (override != null) {
            return Math.max(0, override);
        }
        if (base == null || base <= 0) {
            return 0;
        }
        long limit = isEssential(category) ? (long) base * ESSENTIAL_MULTIPLIER : base;
        limit = (limit * budgetScalePercent + 99L) / 100L;
        return (int) Math.min(limit, 100_000L);
    }

    /**
     * 按好友数与执行间隔给出建议每日额度（供设置页提示）。
     *
     * <p>轮次越密、好友越多，单日访问主页/领取的次数自然越高；基础值按「每轮 1 次 × 轮数」
     * 估算并留 50% 余量，避免默认额度在第 1~2 轮就打满。
     */
    public static int suggestedLimit(int base, int friendCount, int intervalMinutes) {
        if (base <= 0) {
            return 0;
        }
        int roundsPerDay = intervalMinutes > 0 ? Math.min(144, 24 * 60 / intervalMinutes) : 24;
        int perRound = Math.max(1, friendCount / 50 + 1);
        int needed = roundsPerDay * perRound * 3 / 2;
        return Math.max(base, Math.min(needed, base * 10));
    }
}
