package io.github.daqinshihuang.sesame.model.normal.base;

import org.json.JSONObject;

import io.github.daqinshihuang.sesame.model.task.antMember.MemberActionBudget;
import io.github.daqinshihuang.sesame.model.task.antMember.MemberActionPacer;
import io.github.daqinshihuang.sesame.model.task.antMember.MemberLoopGuard;
import io.github.daqinshihuang.sesame.model.task.antMember.MemberRequestGate;
import io.github.daqinshihuang.sesame.model.task.antMember.MemberResultPolicy;
import io.github.daqinshihuang.sesame.util.TimeUtil;

/**
 * 基础配置（{@code normal/base/BaseModel} 自主 RPC 列表）统一请求闸门。
 *
 * <p>{@code BaseModel#taskRpcRequest} 在每轮 ModelTask 启动时执行用户配置的
 * {@code rpcRequestList}（设置页「RPC请求列表及每日执行数」），每个条目直连
 * {@code ApplicationHook.requestString}：
 * <ul>
 *   <li>此前只有用户自填的每日次数（{@code Status.getrpcRequestListToday}）与先写计数再发请求，
 *       没有统一请求预算、节拍、同 key 上限与连续失败/风控熔断；</li>
 *   <li>{@code BaseModel#initData} 启动线程里固定 {@code TimeUtil.sleep(5000)} 等初始化；</li>
 *   <li>请求失败/风控响应只记录 debug 日志，下一轮继续按用户次数照打。</li>
 * </ul>
 *
 * <p>本闸门把自主 RPC 纳入：
 * <ul>
 *   <li>每日预算：按 {@code MemberActionBudget} 的 {@code base.rpc} 分类落盘
 *       {@code base_model_daily_budget.json}（与用户自填次数双重封顶）；</li>
 *   <li>节拍：最小间隔 800ms + 200ms 稳定抖动；原启动等待改由 {@link #pause(long)} 承接；</li>
 *   <li>循环守卫：单轮 100 次请求上限、同 key（方法名 + 请求体）默认 3 次；</li>
 *   <li>熔断：连续 3 次失败、风控（1009 / 验证后继续 / 操作频繁）、繁忙（102）、
 *       终态（参数非法 / 活动结束 / 未开通）、不支持 RPC（400000040）立即停本轮；</li>
 *   <li>结果分级：委托共享 {@link MemberResultPolicy}；次数上限类响应按已完成收尾、
 *       不熔断整轮；{@code serverGuardReplay} 本地冷却回放豁免为 {@code ALREADY_DONE}。</li>
 * </ul>
 *
 * <p>用法：{@code taskRpcRequest()} 入口调 {@link #beginRoundIfIdle()}；请求前
 * {@link #allow(String, String)}；响应后 {@link #record(String)}；循环里用 {@link #isStopped()} 退出。
 */
public final class BaseModelRequestGate {

    /** 单轮最多请求次数（覆盖用户自定义 RPC 列表逐条执行）。 */
    private static final int MAX_ROUND_REQUESTS = 100;
    /** 最小请求间隔（毫秒）。 */
    private static final long MIN_INTERVAL_MS = 400L;
    /** 抖动幅度（毫秒）：稳定伪随机，避免机械固定节奏。 */
    private static final long JITTER_MS = 100L;
    /** 连续失败熔断阈值。 */
    private static final int MAX_CONSECUTIVE_FAILURES = 6;
    /** 同 key 单轮最多尝试次数（默认值；分类放宽/收紧见 {@link #maxAttemptsFor(String)}）。 */
    private static final int DEFAULT_MAX_ATTEMPTS_PER_KEY = 3;
    /** 距上一次请求超过该间隔即视为新一轮（ModelTask 每轮启动时调用一次）。 */
    private static final long ROUND_IDLE_RESET_MS = 60_000L;

    /** 全局闸门：单进程单实例，跨轮由 {@link #beginRound()} / {@link #beginRoundIfIdle()} 重置。 */
    private static final MemberRequestGate GATE = new MemberRequestGate(
            "baseModelRpc",
            new MemberActionPacer(MAX_ROUND_REQUESTS, MIN_INTERVAL_MS, JITTER_MS, MAX_CONSECUTIVE_FAILURES),
            new MemberLoopGuard(MAX_ROUND_REQUESTS, 16, DEFAULT_MAX_ATTEMPTS_PER_KEY,
                    MAX_CONSECUTIVE_FAILURES, 3),
            BaseModelBudget::consume);

    /** 上一次真正发出请求的时间（毫秒）；用于自动识别新一轮。 */
    private static volatile long lastRequestAt;

    private BaseModelRequestGate() {
    }

    /**
     * 入口自动开轮：距上一次请求超过 {@link #ROUND_IDLE_RESET_MS}（或首次调用）时，
     * 重置节拍与守卫并校验业务日预算；同一轮内多次 taskRpcRequest 调用不会重置计数。
     */
    public static void beginRoundIfIdle() {
        long now = System.currentTimeMillis();
        if (lastRequestAt > 0L && now - lastRequestAt < ROUND_IDLE_RESET_MS) {
            return;
        }
        beginRound();
    }

    /** 显式开轮：重置节拍与守卫，并校验业务日预算。 */
    public static void beginRound() {
        GATE.beginRound();
        BaseModelBudget.roll();
        lastRequestAt = System.currentTimeMillis();
    }

    /** 当前是否已熔断（风控 / 繁忙 / 终态 / 不支持 / 连续失败 / 单轮预算耗尽）。 */
    public static boolean isStopped() {
        return GATE.isStopped();
    }

    /**
     * 请求前门控：未熔断 + 同 key 本轮尝试未超上限 + 对应分类每日预算未超限。
     *
     * @param key      方法名 + 请求体（自主 RPC 条目）
     * @param category {@code MemberActionBudget.CAT_BASE_RPC}
     */
    public static boolean allow(String key, String category) {
        if (GATE.isStopped()) {
            return false;
        }
        if (!GATE.tryRequest(key, maxAttemptsFor(category)) || !GATE.consumeBudget(category)) {
            return false;
        }
        lastRequestAt = System.currentTimeMillis();
        return true;
    }

    /** 同 key 单轮尝试上限：自主 RPC 同一条目默认 3 次（避免同一方法+同参数硬刷）。 */
    static int maxAttemptsFor(String category) {
        if (MemberActionBudget.CAT_BASE_RPC.equals(category)) {
            return 3;
        }
        return DEFAULT_MAX_ATTEMPTS_PER_KEY;
    }

    /** 登记一次响应文本：解析后分级；空响应按可重试。 */
    public static void record(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            GATE.record(MemberResultPolicy.Outcome.RETRYABLE);
            return;
        }
        try {
            GATE.record(classify(new JSONObject(raw)));
        } catch (Throwable t) {
            GATE.record(MemberResultPolicy.Outcome.UNKNOWN);
        }
    }

    /** 直接登记一次已解析响应。 */
    public static void record(JSONObject jo) {
        GATE.record(classify(jo));
    }

    /** 直接按共享结果分级登记。 */
    public static void record(MemberResultPolicy.Outcome outcome) {
        GATE.record(outcome);
    }

    /** 登记一次请求异常（网络 / 超时等）：按可重试登记，连续异常同样熔断。 */
    public static void recordFailure() {
        GATE.record(MemberResultPolicy.Outcome.RETRYABLE);
    }

    /** JSON 响应分级：委托共享策略；回放豁免、次数上限单点收尾不熔断整轮。 */
    static MemberResultPolicy.Outcome classify(JSONObject jo) {
        if (jo == null) {
            return MemberResultPolicy.Outcome.UNKNOWN;
        }
        if (jo.optBoolean("serverGuardReplay", false)) {
            return MemberResultPolicy.Outcome.ALREADY_DONE;
        }
        MemberResultPolicy.Outcome shared = MemberResultPolicy.classify(jo);
        if (shared == MemberResultPolicy.Outcome.QUOTA_LIMIT) {
            return MemberResultPolicy.Outcome.ALREADY_DONE;
        }
        return shared;
    }

    /** 文本形态分级（便于单测）。 */
    static MemberResultPolicy.Outcome classify(String raw) {
        if (raw == null) {
            return MemberResultPolicy.Outcome.UNKNOWN;
        }
        if (raw.trim().isEmpty()) {
            return MemberResultPolicy.Outcome.RETRYABLE;
        }
        try {
            return classify(new JSONObject(raw));
        } catch (Throwable t) {
            return MemberResultPolicy.Outcome.UNKNOWN;
        }
    }

    /** 等待到下一次可请求（统一节拍）；已熔断时不等待。 */
    public static void sleep() {
        GATE.sleep();
    }

    /**
     * 兼容原调用点的业务等待（启动等待等）：先走统一节拍，再补足更大的间隔；已熔断时立即返回。
     */
    public static void pause(long interval) {
        if (GATE.isStopped()) {
            return;
        }
        long start = System.currentTimeMillis();
        GATE.sleep();
        long min = Math.max(interval, MIN_INTERVAL_MS);
        long spent = System.currentTimeMillis() - start;
        if (spent < min) {
            TimeUtil.sleep(min - spent);
        }
    }

    /** 熔断原因（日志用）：节拍器原因 / 循环守卫原因。 */
    public static String stopDetail() {
        return GATE.pacerStopReason() + "/" + GATE.guardStopReason();
    }
}
