package io.github.daqinshihuang.sesame.util;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * 反馈驱动的自适应治理（纯 Java、无 Android 依赖、线程安全）。
 *
 * <p>3.9.0 引入的静态门控/预算/熔断在防风控上有效，但所有账号共享同一套保守阈值：
 * 新号与老号、平稳期与命中风控期都是同样的节拍和冷却，用户体感就是「明明没事却半天不动」。
 * 本类把治理从「一刀切固定阈值」升级为「按实时反馈分层」：
 * <ul>
 *   <li><b>动作分级</b>：收能量、做任务、领奖属于 {@link Tier#CORE}，享受独立预算倍率、
 *       局部降档与全局限停豁免；探索/上报类属于 {@link Tier#OPTIONAL}，仍受严格预算；</li>
 *   <li><b>成功加速</b>：连续干净成功会逐级提升加速档（0→1→2），缩短节拍与冷却、放宽并发；</li>
 *   <li><b>失败局部化</b>：请求级软拒绝（1009/102/602/非好友）只给对应分类打局部 penalty，
 *       不把整轮任务熔断；只有验证/账号级限制才触发全局短时护栏；</li>
 *   <li><b>快速恢复</b>：护栏到期或探测成功后立刻回到加速档，不要求长达半小时的「静默洗白」。</li>
 * </ul>
 *
 * <p>安全底线：所有加速都由「连续成功证据」换取，一旦命中验证立刻回到保守档；
 * 状态只保留在内存中，进程重启自然回到初始档，不会把风控解除状态持久化。
 */
public final class AdaptiveGovernance {

    /** 动作优先级分层。 */
    public enum Tier {
        /** 收能量、任务完成、领奖：用户收益主链路，最高优先级 */
        CORE,
        /** 主链路入口与状态探测（主页、好友榜、任务列表） */
        ESSENTIAL,
        /** 探索、道具、上报、游戏等可选动作 */
        OPTIONAL
    }

    /** 命中风险后的处理类别，决定降档力度。 */
    public enum Feedback {
        SUCCESS,
        /** 请求级软拒绝：1009 / 102 / 602 / 非好友 / 系统繁忙 */
        SOFT_REJECT,
        /** 接口级不支持或终态，无声影响其它接口 */
        TERMINAL,
        /** 验证 / 账号级限制 */
        HARD_RISK
    }

    private static final int MAX_BOOST = 2;
    /** 连续多少次干净成功提升一档加速。 */
    private static final int PROMOTE_STREAK = 6;
    /** 连续多少次软拒绝才把全局加速档降一级（单分类局部惩罚立即生效）。 */
    private static final int GLOBAL_DEMOTE_STREAK = 3;
    /** 单分类 penalty 上限，避免局部失败无限叠加。 */
    private static final int MAX_CATEGORY_PENALTY = 3;
    /** 干净成功多少次抵消一次分类 penalty。 */
    private static final int CLEAN_PER_PENALTY = 4;
    /** 硬风控全局护栏基准时长（毫秒）：比旧版 10~30 分钟显著缩短，但足以避开验证弹窗。 */
    private static final long HARD_GUARD_MS = 3 * 60_000L;
    /** 护栏期间每 2 分钟放行一次核心探测。 */
    private static final long CORE_PROBE_MS = 2 * 60_000L;

    /** 加速档对应的节拍倍率（下标即档位） */
    private static final double[] INTERVAL_FACTOR = {1.0d, 0.75d, 0.55d};
    /** 加速档对应的冷却倍率 */
    private static final double[] COOLDOWN_FACTOR = {1.0d, 0.65d, 0.45d};
    /** 加速档对应的默认模型并发上限 */
    private static final int[] MAX_CONCURRENCY = {4, 5, 6};
    /** 加速档对应的单轮默认请求间隔（毫秒） */
    private static final long[] DISPATCH_INTERVAL = {60L, 40L, 25L};
    /** 加速档对应的派发抖动（毫秒） */
    private static final long[] DISPATCH_JITTER = {150L, 100L, 60L};
    /** 分类预算倍率（下标与 Tier.ordinal() 对齐：CORE / ESSENTIAL / OPTIONAL） */
    private static final int[] BUDGET_MULTIPLIER = {5, 3, 1};

    /** 核心接口白名单（GR 日志验证过的收能量/任务/领奖主链路）。 */
    private static final Set<String> CORE_INTERFACES = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "alipay.antforest.forest.h5.queryHomePage",
            "alipay.antforest.forest.h5.queryFriendHomePage",
            "alipay.antmember.forest.h5.queryEnergyRanking",
            "alipay.antforest.forest.h5.fillUserRobFlag",
            "alipay.antmember.forest.h5.pagingQueryEnergyRecord",
            "alipay.antmember.forest.h5.collectEnergy",
            "com.alipay.antfarm.enterFarm",
            "com.alipay.antfarm.listFarmTask",
            "com.alipay.antfarm.doFarmTask",
            "com.alipay.antfarm.receiveFarmTaskAward",
            "com.alipay.antfarm.harvestProduce",
            "com.alipay.antfarm.collectManurePot",
            "com.alipay.neverland.biz.rpc.pickBubbleTaskEnergy",
            "com.alipay.neverland.biz.rpc.queryTaskCenter",
            "com.alipay.neverland.biz.rpc.offlineAward"
    )));

    private static final Set<String> CORE_CATEGORIES = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "forest.collect", "forest.task", "farm.task", "farm.collect",
            "sesame.claim", "cert.receive", "game.prize", "gold.collect",
            "sports.task", "sports.claim", "ocean.task", "ocean.claim",
            "orchard.task", "orchard.claim", "task.award", "task.claim"
    )));

    private static final Set<String> ESSENTIAL_CATEGORIES = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "forest.query", "farm.query", "task.fetch", "task.query",
            "sesame.task", "cert.page", "gold.sign", "member.sign",
            "sports.query", "ocean.query", "orchard.query", "base.rpc"
    )));

    private static int boost = 0;
    private static int successStreak = 0;
    private static int softStreak = 0;
    private static long guardUntil = 0L;
    private static long lastCoreProbeAt = 0L;
    private static final java.util.Map<String, Integer> CATEGORY_PENALTY =
            new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.Map<String, Integer> CATEGORY_CLEAN =
            new java.util.concurrent.ConcurrentHashMap<>();

    private AdaptiveGovernance() {
    }

    /** 当前加速档 0~2。 */
    public static synchronized int boostLevel() {
        decayIfNeeded(System.currentTimeMillis());
        return guardUntil > System.currentTimeMillis() ? 0 : boost;
    }

    /** 分类优先级。 */
    public static Tier tier(String category) {
        if (category == null) {
            return Tier.OPTIONAL;
        }
        String key = category.trim().toLowerCase(Locale.ROOT);
        if (CORE_CATEGORIES.contains(key)) {
            return Tier.CORE;
        }
        if (ESSENTIAL_CATEGORIES.contains(key)) {
            return Tier.ESSENTIAL;
        }
        return Tier.OPTIONAL;
    }

    /** 是否为收能量/做任务/领奖主链路接口。 */
    public static boolean isCoreInterface(String method) {
        return method != null && CORE_INTERFACES.contains(method.trim());
    }

    /** 分类每日预算倍率：主链 5 倍、入口 3 倍、探索 1 倍。 */
    public static int budgetMultiplier(String category) {
        return BUDGET_MULTIPLIER[tier(category).ordinal()];
    }

    /** 分类允许的最大连续失败次数；主链路不会因为一两次抖动熔断整轮。 */
    public static int maxConsecutiveFailures(String category) {
        switch (tier(category)) {
            case CORE:
                return 6;
            case ESSENTIAL:
                return 5;
            default:
                return 3;
        }
    }

    /** 全局限停期间是否放行该分类（核心主链照常收能量/领奖）。 */
    public static boolean bypassesGlobalSuspend(String category) {
        return tier(category) == Tier.CORE;
    }

    /** 当前反馈档下建议的最大模型并发数（不超过用户配置上限 8）。 */
    public static int maxConcurrency() {
        return MAX_CONCURRENCY[boostLevel()];
    }

    /** 当前反馈档下的模型派发间隔（毫秒）。 */
    public static long dispatchIntervalMs() {
        return DISPATCH_INTERVAL[boostLevel()];
    }

    /** 当前反馈档下的模型派发抖动（毫秒）。 */
    public static long dispatchJitterMs() {
        return DISPATCH_JITTER[boostLevel()];
    }

    /** 分类实际节拍倍率：加速档降低间隔，软拒绝分类局部放慢。 */
    public static double intervalFactor(String category) {
        double base = INTERVAL_FACTOR[boostLevel()];
        Tier t = tier(category);
        if (t == Tier.CORE) {
            base *= 0.8d;
        }
        int penalty = penaltyOf(category);
        if (penalty > 0) {
            base *= 1.0d + 0.35d * penalty;
        }
        return Math.max(0.35d, Math.min(3.0d, base));
    }

    /** 接口冷却倍率：核心主链更短，硬风控护栏期不缩短。 */
    public static double cooldownFactor(String category) {
        if (guardUntil > System.currentTimeMillis()) {
            return 1.0d;
        }
        double factor = COOLDOWN_FACTOR[boostLevel()];
        if (tier(category) == Tier.CORE) {
            factor *= 0.6d;
        }
        return Math.max(0.35d, Math.min(1.0d, factor));
    }

    /** 硬风控护栏是否生效。 */
    public static boolean inHardGuard(long nowMillis) {
        return nowMillis < guardUntil;
    }

    /** 硬风控护栏下是否放行一次核心探测。 */
    public static synchronized boolean allowCoreProbe(long nowMillis) {
        if (nowMillis >= guardUntil) {
            return false;
        }
        if (nowMillis - lastCoreProbeAt < CORE_PROBE_MS) {
            return false;
        }
        lastCoreProbeAt = nowMillis;
        return true;
    }

    /** 硬风控护栏到期时间戳。 */
    public static long guardUntil() {
        return guardUntil;
    }

    /** 护栏时长（毫秒）；供 ServerGuard 缩短全局限停。 */
    public static long hardGuardMs() {
        return HARD_GUARD_MS;
    }

    /** 登记一次真实应答反馈。 */
    public static synchronized void record(Feedback feedback, String category) {
        long now = System.currentTimeMillis();
        decayIfNeeded(now);
        if (feedback == null) {
            return;
        }
        switch (feedback) {
            case SUCCESS:
                successStreak++;
                softStreak = 0;
                if (category != null && !category.isEmpty()) {
                    int penalty = penaltyOf(category);
                    if (penalty > 0) {
                        int clean = CATEGORY_CLEAN.getOrDefault(category, 0) + 1;
                        if (clean >= CLEAN_PER_PENALTY) {
                            CATEGORY_CLEAN.put(category, 0);
                            CATEGORY_PENALTY.put(category, penalty - 1);
                        } else {
                            CATEGORY_CLEAN.put(category, clean);
                        }
                    }
                }
                if (guardUntil <= now && boost < MAX_BOOST && successStreak >= PROMOTE_STREAK * (boost + 1)) {
                    boost++;
                    successStreak = 0;
                }
                break;
            case SOFT_REJECT:
                successStreak = 0;
                softStreak++;
                if (category != null && !category.isEmpty()) {
                    CATEGORY_PENALTY.put(category, Math.min(MAX_CATEGORY_PENALTY, penaltyOf(category) + 1));
                    CATEGORY_CLEAN.put(category, 0);
                }
                if (softStreak >= GLOBAL_DEMOTE_STREAK && boost > 0) {
                    boost--;
                    softStreak = 0;
                }
                break;
            case TERMINAL:
                // 终态只影响该接口本身，不降全局档
                break;
            case HARD_RISK:
                successStreak = 0;
                softStreak = 0;
                boost = 0;
                guardUntil = now + HARD_GUARD_MS;
                lastCoreProbeAt = 0L;
                break;
            default:
                break;
        }
    }

    /** 单次分类局部惩罚，仅供诊断与单测。 */
    public static synchronized int categoryPenalty(String category) {
        return penaltyOf(category);
    }

    /** 护栏到期后恢复探测：成功时调用，立刻解除护栏回到加速评估。 */
    public static synchronized void clearHardGuard() {
        guardUntil = 0L;
        lastCoreProbeAt = 0L;
        softStreak = 0;
    }

    /** 测试/手动复位全部内存状态。 */
    public static synchronized void reset() {
        boost = 0;
        successStreak = 0;
        softStreak = 0;
        guardUntil = 0L;
        lastCoreProbeAt = 0L;
        CATEGORY_PENALTY.clear();
        CATEGORY_CLEAN.clear();
    }

    private static int penaltyOf(String category) {
        if (category == null || category.isEmpty()) {
            return 0;
        }
        Integer v = CATEGORY_PENALTY.get(category);
        return v == null ? 0 : v;
    }

    private static void decayIfNeeded(long now) {
        if (guardUntil > 0L && now >= guardUntil) {
            guardUntil = 0L;
            lastCoreProbeAt = 0L;
        }
    }
}
