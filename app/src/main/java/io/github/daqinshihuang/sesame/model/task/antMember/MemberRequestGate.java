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
    private String dayKey = "";

    public MemberRequestGate(String scope) {
        this(scope, new MemberActionPacer(), new MemberLoopGuard(), null);
    }

    public MemberRequestGate(String scope, MemberActionPacer pacer, MemberLoopGuard guard) {
        this(scope, pacer, guard, null);
    }

    public MemberRequestGate(String scope, MemberActionPacer pacer, MemberLoopGuard guard, BudgetGate budgetGate) {
        this.scope = scope == null ? "" : scope.trim();
        this.pacer = pacer == null ? new MemberActionPacer() : pacer;
        this.guard = guard == null ? new MemberLoopGuard() : guard;
        this.budgetGate = budgetGate;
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

    /** 扣一次共享的会员每日预算；超限时由 BaseAntMember 按分类打当日日志。未注入预算入口时放行（仅限单测/独立使用）。 */
    public boolean consumeBudget(String category) {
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
