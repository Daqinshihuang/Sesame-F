package io.github.daqinshihuang.sesame.model.task.antMember;

import org.json.JSONObject;

import io.github.daqinshihuang.sesame.data.PerformanceMode;
import io.github.daqinshihuang.sesame.util.TimeUtil;

/**
 * 会员（antMember）子模块请求闸门：给炼金、金豆夺宝、游戏中心、小游戏上报这些不继承
 * {@link BaseAntMember} 的静态工具类，提供与主链路一致的「每日预算门控 + 最小间隔/抖动节拍 +
 * 轮内尝试上限/去重 + 风控/连续失败/上限熔断」。
 *
 * <p>为什么单独一个闸门：
 * <ul>
 *   <li>{@link SesameAlchemy}、{@link GameCenter} 是静态工具类，不能继承 BaseAntMember，
 *       但共用同一份 {@code member_daily_budget.json}（通过 {@link BaseAntMember#consumeBudget}）；</li>
 *   <li>{@link GameCenter} 的手动运行 / 零点提现与 {@link GameCenterMiniGameReporter} 会被
 *       主轮以外的入口调用，不能共用主轮的 PACER/GUARD 状态，否则会互相重置熔断或串用计数；</li>
 *   <li>小游戏上报按设备维度频繁调用，需要跨调用保留熔断、只在跨天时重置（{@link #beginDayIfNeeded}）。</li>
 * </ul>
 *
 * <p>用法：轮询型模块在入口 {@link #beginRound()}；跨调用模块用 {@link #beginDayIfNeeded()}；
 * 请求前 {@link #consumeBudget(String)} / {@link #tryRequest(String)} / {@link #claim(String)}，
 * 请求前等待 {@link #sleep()}，请求后 {@link #record(MemberResultPolicy.Outcome)}（或 {@link #record(JSONObject)}），
 * 循环里用 {@link #isStopped()} 及时退出。纯逻辑封装（仅 {@link #sleep()} 会真实等待），线程安全。
 */
public final class MemberRequestGate {

    /** 共享每日预算入口：接入方传 {@code BaseAntMember::consumeBudget}，纯逻辑单测可传自定义实现。 */
    public interface BudgetGate {
        boolean consume(String category);
    }

    private final String scope;
    private final MemberActionPacer pacer;
    private final MemberLoopGuard guard;
    private final BudgetGate budgetGate;
    /** 核心入口分类：预算耗尽时仍放行（只受节拍、同 key 上限与熔断约束）。 */
    private final java.util.Set<String> coreCategories;
    /** 核心入口接口（key 的接口路径部分）：预算耗尽时仍放行。 */
    private final java.util.Set<String> coreApis;
    private String dayKey = "";

    public MemberRequestGate(String scope) {
        this(scope, new MemberActionPacer(), new MemberLoopGuard(), null);
    }

    public MemberRequestGate(String scope, MemberActionPacer pacer, MemberLoopGuard guard) {
        this(scope, pacer, guard, null);
    }

    public MemberRequestGate(String scope, MemberActionPacer pacer, MemberLoopGuard guard, BudgetGate budgetGate) {
        this(scope, pacer, guard, budgetGate, null, null);
    }

    /**
     * @param coreCategories 不允许被每日预算拦下的分类（如模块的唯一入口所在分类），可为空
     * @param coreApis       不允许被每日预算拦下的接口路径，可为空
     */
    public MemberRequestGate(String scope, MemberActionPacer pacer, MemberLoopGuard guard, BudgetGate budgetGate,
                            java.util.Set<String> coreCategories, java.util.Set<String> coreApis) {
        this.scope = scope == null ? "" : scope.trim();
        this.pacer = pacer == null ? new MemberActionPacer() : pacer;
        this.guard = guard == null ? new MemberLoopGuard() : guard;
        this.budgetGate = budgetGate;
        this.coreCategories = coreCategories;
        this.coreApis = coreApis;
    }

    /** 轮询型模块每轮开头调用：重置节拍与守卫，并记录当前业务日。 */
    public synchronized void beginRound() {
        dayKey = MemberClock.todayKey(System.currentTimeMillis());
        pacer.reset();
        guard.beginRound();
    }

    /** 跨调用模块使用：同一业务日内保留熔断与计数，跨天自动重置。 */
    public void beginDayIfNeeded() {
        beginDayIfNeeded(System.currentTimeMillis());
    }

    /** 可注入时间的版本，便于测试跨天重置。 */
    public synchronized void beginDayIfNeeded(long nowMillis) {
        String today = MemberClock.todayKey(nowMillis);
        if (!today.equals(dayKey)) {
            dayKey = today;
            pacer.reset();
            guard.beginRound();
        }
    }

    /**
     * 扣一次共享的会员每日预算；超限时由各模块按分类打当日日志。
     * <p>额度用完只跳过当前这一项，不熔断整轮：一个分类（例如运动「其它」）打满时，
     * 同轮其它分类的步骤仍然要跑完。3.9.0 曾按「连续三类都打满就提前收尾」处理，
     * 实测表现为模块整轮 0 秒结束（运动中心一次就停掉文体中心/抢好友/任务等全部子步骤），
     * 用户体感明显弱于 3.8.2，因此改回「只跳过被拒的那一次请求」。
     */
    public synchronized boolean consumeBudget(String category) {
        // 火力全开不再消耗或校验每日预算；其它档位保持模块自己的额度。
        if (PerformanceMode.isUnlimitedBudget()) {
            return true;
        }
        BudgetGate gate = budgetGate;
        if (gate == null) {
            return true;
        }
        return gate.consume(category);
    }

    /**
     * 是否属于「核心入口」：分类或接口命中即视为核心，不扣也不校验每日预算。
     *
     * <p>用于模块唯一入口（运动中心上报步数、神奇海洋状态/首页）这类接口——它们被预算拦下时，
     * 整个模块当天连状态都读不到，表现成「本轮无操作、RPC 0 次」，用户看到的就是这个任务不干活。
     * 核心入口仍受节拍、同 key 单轮上限与风控熔断约束，不会无限刷。
     */
    public boolean isCore(String key, String category) {
        if (category != null && coreCategories != null && coreCategories.contains(category)) {
            return true;
        }
        if (key == null || coreApis == null || coreApis.isEmpty()) {
            return false;
        }
        int bar = key.indexOf('|');
        String api = (bar < 0 ? key : key.substring(0, bar)).trim();
        return coreApis.contains(api);
    }

    /** 占一次本轮请求预算。 */
    public boolean tryRequest() {
        return guard.tryRequest();
    }

    /** 按本闸门 scope + key 限制本轮尝试次数（默认 3 次）并计预算。 */
    public boolean tryRequest(String key) {
        return guard.tryRequest(scope, key);
    }

    /** 按本闸门 scope + key 限制本轮尝试次数（自定义上限）并计预算。 */
    public boolean tryRequest(String key, int maxAttempts) {
        return guard.tryRequest(scope, key, maxAttempts);
    }

    /** 按本闸门 scope + key 做轮内去重：同一 key 本轮只返回 true 一次。 */
    public boolean claim(String key) {
        return guard.claim(scope, key);
    }

    /** 指定其它 scope 的轮内去重（跨模块共用同一去重集合时使用）。 */
    public boolean claim(String otherScope, String key) {
        return guard.claim(otherScope, key);
    }

    /** 试图进入下一轮/下一页；超过最大轮次返回 false。 */
    public boolean tryNextRound() {
        return guard.tryNextRound();
    }

    /** 该 key 本轮是否已被处理过。 */
    public boolean isClaimed(String key) {
        return guard.isClaimed(scope, key);
    }

    /** 是否还能发起请求：节拍器与守卫都未熔断。 */
    public boolean isStopped() {
        // 轻装上阵起关闭中央熔断闸门；独立的风控/冷却由 ServerGuard 保留到解除封印。
        if (PerformanceMode.isCircuitBreakerOff()) {
            return false;
        }
        return pacer.isStopped() || guard.isStopped();
    }

    /**
     * 登记一次请求结果：节拍器与守卫同步驱动熔断。
     *
     * @return 是否仍可继续
     */
    public boolean record(MemberResultPolicy.Outcome outcome) {
        long now = System.currentTimeMillis();
        boolean pacerOk = pacer.record(outcome, now);
        boolean guardOk = guard.record(outcome);
        return pacerOk && guardOk;
    }

    /** 按响应对象分级后登记（null / 解析失败按 UNKNOWN 处理）。 */
    public boolean record(JSONObject jo) {
        return record(MemberResultPolicy.classify(jo));
    }

    /** 按响应文本分级后登记；非 JSON 文本按 UNKNOWN 处理。 */
    public boolean recordText(String text) {
        if (text == null || text.trim().isEmpty()) {
            return record(MemberResultPolicy.Outcome.RETRYABLE);
        }
        try {
            return record(new JSONObject(text));
        } catch (Throwable ignored) {
            return record(MemberResultPolicy.Outcome.UNKNOWN);
        }
    }

    /** 按节拍器等待到下一次可请求；已熔断时不再等待（调用方应检查 {@link #isStopped()} 退出循环）。 */
    public void sleep() {
        if (PerformanceMode.isCooldownOff() || isStopped()) {
            return;
        }
        long wait = pacer.delayBeforeNext(System.currentTimeMillis());
        if (wait > 0L) {
            TimeUtil.sleep(wait);
        }
    }

    /** 距下一次可请求的等待毫秒数（不真实等待，供埋点与测试）。 */
    public long delayBeforeNext(long nowMillis) {
        return PerformanceMode.isCooldownOff() ? 0L : pacer.delayBeforeNext(nowMillis);
    }

    /** 轮末登记本轮摘要：连续多轮摘要无变化判定无进展。 */
    public boolean noteIteration(String signature) {
        return guard.noteIteration(signature);
    }

    public String scope() {
        return scope;
    }

    public MemberActionPacer pacer() {
        return pacer;
    }

    public MemberLoopGuard guard() {
        return guard;
    }

    public MemberActionPacer.StopReason pacerStopReason() {
        return pacer.stopReason();
    }

    public MemberLoopGuard.StopReason guardStopReason() {
        return guard.stopReason();
    }
}
