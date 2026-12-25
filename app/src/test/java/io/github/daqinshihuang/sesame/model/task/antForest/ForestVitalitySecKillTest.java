package io.github.daqinshihuang.sesame.model.task.antForest;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.Calendar;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.Set;

import org.json.JSONObject;
import org.junit.Test;

import io.github.daqinshihuang.sesame.model.task.antMember.MemberClock;
import io.github.daqinshihuang.sesame.model.task.antMember.MemberResultPolicy;

/**
 * 活力值 12 点秒杀纯逻辑测试：响应分级、闸门结果映射、下一整点滚动与勾选顺序。
 * <p>不依赖 Android / 网络；秒杀发射流程只走静态调度与门控，纯逻辑可离线回归。
 */
public class ForestVitalitySecKillTest {

    private static ForestVitalitySecKill.Outcome classify(String json) {
        try {
            return ForestVitalitySecKill.classifyExchange(new JSONObject(json));
        } catch (org.json.JSONException e) {
            throw new AssertionError(e);
        }
    }

    private static long beijing(int hour, int minute, int second) {
        Calendar c = Calendar.getInstance(MemberClock.BUSINESS_TZ);
        c.set(2026, Calendar.JANUARY, 5, hour, minute, second);
        c.set(Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }

    @Test
    public void nullAndReplayResponses() {
        assertEquals(ForestVitalitySecKill.Outcome.UNKNOWN,
                ForestVitalitySecKill.classifyExchange(null));
        // 本地冷却回放没有真正发出请求：按幂等处理，不能当失败累计熔断
        assertEquals(ForestVitalitySecKill.Outcome.ALREADY_DONE,
                classify("{\"serverGuardReplay\":true}"));
    }

    @Test
    public void successForms() {
        assertEquals(ForestVitalitySecKill.Outcome.SUCCESS,
                classify("{\"success\":true,\"desc\":\"处理成功\"}"));
        assertEquals(ForestVitalitySecKill.Outcome.SUCCESS,
                classify("{\"isSuccess\":true}"));
        assertEquals(ForestVitalitySecKill.Outcome.SUCCESS,
                classify("{\"resultCode\":\"SUCCESS\"}"));
        assertEquals(ForestVitalitySecKill.Outcome.SUCCESS,
                classify("{\"resultCode\":\"100\"}"));
        assertEquals(ForestVitalitySecKill.Outcome.SUCCESS,
                classify("{\"resultCode\":200}"));
    }

    @Test
    public void riskComesFirstAndStopsRound() {
        assertEquals(ForestVitalitySecKill.Outcome.RISK,
                classify("{\"success\":false,\"desc\":\"人气太旺，请稍后再试\"}"));
        assertEquals(ForestVitalitySecKill.Outcome.RISK,
                classify("{\"success\":false,\"resultCode\":\"1009\",\"desc\":\"安全验证\"}"));
        assertEquals(ForestVitalitySecKill.Outcome.RISK,
                classify("{\"success\":false,\"desc\":\"风控拦截\"}"));
        // 风控优先于「未开始/抢光」等业务词，避免把风控页面误判为无货后继续猛打
        assertEquals(ForestVitalitySecKill.Outcome.RISK,
                classify("{\"success\":false,\"desc\":\"请完成验证，验证后继续\"}"));
    }

    @Test
    public void notStartedWaitsForNextShot() {
        assertEquals(ForestVitalitySecKill.Outcome.NOT_STARTED,
                classify("{\"success\":false,\"desc\":\"秒杀未开始\"}"));
        assertEquals(ForestVitalitySecKill.Outcome.NOT_STARTED,
                classify("{\"success\":false,\"desc\":\"活动还没开始\"}"));
        assertEquals(ForestVitalitySecKill.Outcome.NOT_STARTED,
                classify("{\"success\":false,\"desc\":\"商品尚未开始\"}"));
    }

    @Test
    public void alreadyDoneAndInsufficient() {
        assertEquals(ForestVitalitySecKill.Outcome.ALREADY_DONE,
                classify("{\"success\":false,\"desc\":\"已兑换过该商品\"}"));
        assertEquals(ForestVitalitySecKill.Outcome.INSUFFICIENT,
                classify("{\"success\":false,\"errorMsg\":\"活力值不足\"}"));
        assertEquals(ForestVitalitySecKill.Outcome.INSUFFICIENT,
                classify("{\"success\":false,\"desc\":\"活力值余额不足\"}"));
    }

    @Test
    public void soldOutLimitBusyTerminal() {
        assertEquals(ForestVitalitySecKill.Outcome.SOLD_OUT,
                classify("{\"success\":false,\"desc\":\"已抢光\"}"));
        assertEquals(ForestVitalitySecKill.Outcome.SOLD_OUT,
                classify("{\"success\":false,\"desc\":\"库存不足\"}"));
        assertEquals(ForestVitalitySecKill.Outcome.SOLD_OUT,
                classify("{\"success\":false,\"desc\":\"已售罄\"}"));
        assertEquals(ForestVitalitySecKill.Outcome.LIMIT,
                classify("{\"success\":false,\"desc\":\"秒杀已结束\"}"));
        assertEquals(ForestVitalitySecKill.Outcome.LIMIT,
                classify("{\"success\":false,\"desc\":\"兑换达上限\"}"));
        assertEquals(ForestVitalitySecKill.Outcome.LIMIT,
                classify("{\"success\":false,\"desc\":\"商品已下架\"}"));
        assertEquals(ForestVitalitySecKill.Outcome.BUSY,
                classify("{\"success\":false,\"desc\":\"系统繁忙\"}"));
        assertEquals(ForestVitalitySecKill.Outcome.BUSY,
                classify("{\"desc\":\"当前人数过多\",\"code\":\"102\"}"));
        assertEquals(ForestVitalitySecKill.Outcome.TERMINAL,
                classify("{\"success\":false,\"resultCode\":\"1004\",\"desc\":\"参数非法\"}"));
        assertEquals(ForestVitalitySecKill.Outcome.TERMINAL,
                classify("{\"success\":false,\"desc\":\"未登录\"}"));
        assertEquals(ForestVitalitySecKill.Outcome.UNKNOWN,
                classify("{\"foo\":\"bar\"}"));
    }

    @Test
    public void gateOutcomeOnlyTripsOnRisk() {
        assertEquals(MemberResultPolicy.Outcome.RISK_CONTROL,
                ForestVitalitySecKill.gateOutcome(ForestVitalitySecKill.Outcome.RISK));
        assertEquals(MemberResultPolicy.Outcome.SUCCESS,
                ForestVitalitySecKill.gateOutcome(ForestVitalitySecKill.Outcome.SUCCESS));
        // 单件无货/上限/已结束/未开始/繁忙都只作业务结果，不熔断整轮（同批其它商品还要抢）
        for (ForestVitalitySecKill.Outcome o : EnumSet.of(
                ForestVitalitySecKill.Outcome.ALREADY_DONE,
                ForestVitalitySecKill.Outcome.NOT_STARTED,
                ForestVitalitySecKill.Outcome.BUSY,
                ForestVitalitySecKill.Outcome.SOLD_OUT,
                ForestVitalitySecKill.Outcome.LIMIT,
                ForestVitalitySecKill.Outcome.INSUFFICIENT,
                ForestVitalitySecKill.Outcome.UNKNOWN)) {
            assertEquals(MemberResultPolicy.Outcome.SUCCESS,
                    ForestVitalitySecKill.gateOutcome(o));
        }
        assertEquals(MemberResultPolicy.Outcome.ALREADY_DONE,
                ForestVitalitySecKill.gateOutcome(ForestVitalitySecKill.Outcome.TERMINAL));
        assertEquals(MemberResultPolicy.Outcome.RETRYABLE,
                ForestVitalitySecKill.gateOutcome(null));
    }

    @Test
    public void nextNoonWithinWindowOrScrollToNextDay() {
        assertEquals(beijing(12, 0, 0), ForestVitalitySecKill.nextNoonMillis(beijing(9, 0, 0)));
        assertEquals(beijing(12, 0, 0), ForestVitalitySecKill.nextNoonMillis(beijing(11, 59, 59)));
        // 仍在 5 分钟补抢窗口内：返回今天的 12:00，让晚启动的进程立即补一枪
        assertEquals(beijing(12, 0, 0), ForestVitalitySecKill.nextNoonMillis(beijing(12, 2, 0)));
        assertEquals(beijing(12, 0, 0), ForestVitalitySecKill.nextNoonMillis(beijing(12, 5, 4)));
        // 过窗（含 5 秒缓冲）：滚到次日 12:00
        Calendar c = Calendar.getInstance(MemberClock.BUSINESS_TZ);
        c.set(2026, Calendar.JANUARY, 5, 12, 0, 0);
        c.set(Calendar.MILLISECOND, 0);
        c.add(Calendar.DAY_OF_YEAR, 1);
        assertEquals(c.getTimeInMillis(),
                ForestVitalitySecKill.nextNoonMillis(beijing(12, 5, 7)));
    }

    @Test
    public void orderedSkusKeepsSelectionOrder() {
        Set<String> selected = new LinkedHashSet<>(Arrays.asList("b", " a ", "", null, "b", "a", "c"));
        assertEquals(Arrays.asList("b", "a", "c"), ForestVitalitySecKill.orderedSkus(selected));
        assertTrue(ForestVitalitySecKill.orderedSkus(null).isEmpty());
    }
}
