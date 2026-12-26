package io.github.daqinshihuang.sesame.model.task.antMember;

import org.json.JSONObject;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class MemberResultPolicyTest {

    private static JSONObject jo(String key, Object value) throws Exception {
        JSONObject o = new JSONObject();
        o.put(key, value);
        return o;
    }

    @Test
    public void successBooleansAndCodes() throws Exception {
        assertEquals(MemberResultPolicy.Outcome.SUCCESS,
                MemberResultPolicy.classify(jo("success", true)));
        assertEquals(MemberResultPolicy.Outcome.SUCCESS,
                MemberResultPolicy.classify(jo("isSuccess", true)));
        assertEquals(MemberResultPolicy.Outcome.SUCCESS,
                MemberResultPolicy.classify(jo("resultCode", "SUCCESS")));
        assertEquals(MemberResultPolicy.Outcome.SUCCESS,
                MemberResultPolicy.classify(jo("resultCode", "100")));
        assertEquals(MemberResultPolicy.Outcome.SUCCESS,
                MemberResultPolicy.classify(jo("code", "100000000")));
        assertEquals(MemberResultPolicy.Outcome.UNKNOWN,
                MemberResultPolicy.classify((JSONObject) null));
    }

    @Test
    public void riskControlOutranksSuccess() throws Exception {
        JSONObject o = new JSONObject();
        o.put("success", true);
        o.put("resultCode", "1009");
        assertEquals(MemberResultPolicy.Outcome.RISK_CONTROL, MemberResultPolicy.classify(o));
        assertEquals(MemberResultPolicy.Outcome.RISK_CONTROL,
                MemberResultPolicy.classify("1009", "人气太旺"));
        assertTrue(MemberResultPolicy.isRisk(jo("errorTip", "1009")));
        assertFalse(MemberResultPolicy.isRisk(jo("success", true)));
        assertTrue(MemberResultPolicy.shouldStopDay(MemberResultPolicy.Outcome.RISK_CONTROL));
    }

    @Test
    public void quotaLimitCodesAreNotRisk() {
        for (String code : new String[]{"600000027", "600000028", "600000029", "600000031"}) {
            MemberResultPolicy.Outcome o = MemberResultPolicy.classify(code, "");
            assertEquals(code, MemberResultPolicy.Outcome.QUOTA_LIMIT, o);
            assertTrue(code, MemberResultPolicy.shouldStopDay(o));
            assertTrue(code, MemberResultPolicy.shouldStopLoop(o));
        }
        assertEquals(MemberResultPolicy.Outcome.QUOTA_LIMIT,
                MemberResultPolicy.classify("B_OVER_LIMIT_COUNT_OF_THROW_FROM", ""));
        assertEquals(MemberResultPolicy.Outcome.QUOTA_LIMIT,
                MemberResultPolicy.classify("", "今日已达上限"));
        assertEquals(MemberResultPolicy.Outcome.QUOTA_LIMIT,
                MemberResultPolicy.classify("", "权益已抢光"));
    }

    @Test
    public void alreadyDoneIsSuccessLikeAndNotRetried() {
        assertEquals(MemberResultPolicy.Outcome.ALREADY_DONE,
                MemberResultPolicy.classify("HAS_RECEIVED", ""));
        assertEquals(MemberResultPolicy.Outcome.ALREADY_DONE,
                MemberResultPolicy.classify("RECEIVED", ""));
        assertEquals(MemberResultPolicy.Outcome.ALREADY_DONE,
                MemberResultPolicy.classify("", "今日已签到"));
        assertEquals(MemberResultPolicy.Outcome.ALREADY_DONE,
                MemberResultPolicy.classify("", "已经领取过了"));
        assertEquals(MemberResultPolicy.Outcome.ALREADY_DONE,
                MemberResultPolicy.classify("", "无法重复领取"));
        assertTrue(MemberResultPolicy.isSuccessLike(MemberResultPolicy.Outcome.ALREADY_DONE));
        assertTrue(MemberResultPolicy.isSuccessLike(MemberResultPolicy.Outcome.SUCCESS));
        assertFalse(MemberResultPolicy.canRetry(MemberResultPolicy.Outcome.ALREADY_DONE));
        assertFalse(MemberResultPolicy.shouldStopLoop(MemberResultPolicy.Outcome.ALREADY_DONE));
        assertFalse(MemberResultPolicy.shouldStopDay(MemberResultPolicy.Outcome.ALREADY_DONE));
    }

    @Test
    public void busyIsNeitherLoopStopNorDayStop() {
        MemberResultPolicy.Outcome o1 = MemberResultPolicy.classify("102", "");
        MemberResultPolicy.Outcome o2 = MemberResultPolicy.classify("", "系统繁忙，请稍后再试。");
        MemberResultPolicy.Outcome o3 = MemberResultPolicy.classify("", "服务器开小差了");
        assertEquals(MemberResultPolicy.Outcome.SERVER_BUSY, o1);
        assertEquals(MemberResultPolicy.Outcome.SERVER_BUSY, o2);
        assertEquals(MemberResultPolicy.Outcome.SERVER_BUSY, o3);
        // 3.9.1：102 只跳过当前项，由连续失败阈值收敛，不再熔断整轮
        assertFalse(MemberResultPolicy.shouldStopLoop(o1));
        assertFalse(MemberResultPolicy.shouldStopDay(o1));
    }

    @Test
    public void retryableAndTerminalAndUnsupported() {
        assertEquals(MemberResultPolicy.Outcome.RETRYABLE,
                MemberResultPolicy.classify("3000", ""));
        assertEquals(MemberResultPolicy.Outcome.RETRYABLE,
                MemberResultPolicy.classify("", "网络超时，请稍后再试"));
        assertEquals(MemberResultPolicy.Outcome.RETRYABLE,
                MemberResultPolicy.classify("", "Business Concurrence Intercept timeout"));
        assertEquals(MemberResultPolicy.Outcome.TERMINAL,
                MemberResultPolicy.classify("1004", ""));
        assertEquals(MemberResultPolicy.Outcome.TERMINAL,
                MemberResultPolicy.classify("", "活动已结束"));
        assertEquals(MemberResultPolicy.Outcome.TERMINAL,
                MemberResultPolicy.classify("", "商家服务未开通"));
        assertEquals(MemberResultPolicy.Outcome.UNSUPPORTED,
                MemberResultPolicy.classify("400000040", ""));
        assertEquals(MemberResultPolicy.Outcome.UNSUPPORTED,
                MemberResultPolicy.classify("", "XRiverNotFound"));
        assertTrue(MemberResultPolicy.canRetry(MemberResultPolicy.Outcome.RETRYABLE));
        assertFalse(MemberResultPolicy.shouldStopDay(MemberResultPolicy.Outcome.RETRYABLE));
        // 3.9.1：终态/不支持只跳过单项，不再熔断整轮
        assertFalse(MemberResultPolicy.shouldStopLoop(MemberResultPolicy.Outcome.TERMINAL));
        assertFalse(MemberResultPolicy.shouldStopLoop(MemberResultPolicy.Outcome.UNSUPPORTED));
        assertFalse(MemberResultPolicy.shouldStopLoop(MemberResultPolicy.Outcome.SERVER_BUSY));
    }

    @Test
    public void retryDelayIsExponentialAndCapped() {
        assertEquals(2000L, MemberResultPolicy.retryDelayMs(1));
        assertEquals(4000L, MemberResultPolicy.retryDelayMs(2));
        assertEquals(8000L, MemberResultPolicy.retryDelayMs(3));
        assertEquals(16000L, MemberResultPolicy.retryDelayMs(4));
        assertEquals(30000L, MemberResultPolicy.retryDelayMs(5));
        assertEquals(30000L, MemberResultPolicy.retryDelayMs(99));
        assertEquals(2000L, MemberResultPolicy.retryDelayMs(0));
    }

    @Test
    public void codeAndDescExtractionFallsBackAcrossFields() throws Exception {
        assertEquals("1004", MemberResultPolicy.codeOf(jo("error", "1004")));
        assertEquals("E1", MemberResultPolicy.codeOf(jo("errorTip", "E1")));
        assertEquals("", MemberResultPolicy.codeOf((JSONObject) null));
        assertEquals("今日领取上限", MemberResultPolicy.descOf(jo("resultDesc", "今日领取上限")));
        assertEquals("繁忙", MemberResultPolicy.descOf(jo("errorMessage", "繁忙")));
        assertEquals("", MemberResultPolicy.descOf((JSONObject) null));
    }

    @Test
    public void autoSignHelpers() throws Exception {
        JSONObject done = new JSONObject();
        done.put("autoSignInSuccess", true);
        assertTrue(MemberResultPolicy.isAutoSignDone(done));
        JSONObject notDone = new JSONObject();
        notDone.put("autoSignInSuccess", false);
        assertFalse(MemberResultPolicy.isAutoSignDone(notDone));
        assertFalse(MemberResultPolicy.isAutoSignDone(new JSONObject()));
        assertFalse(MemberResultPolicy.isAutoSignDone(null));

        JSONObject wf = new JSONObject();
        JSONObject result = new JSONObject();
        JSONObject info = new JSONObject();
        info.put("signApplyDone", true);
        result.put("todaySignInfo", info);
        wf.put("result", result);
        assertTrue(MemberResultPolicy.isSignApplyDone(wf));
        info.put("signApplyDone", false);
        assertFalse(MemberResultPolicy.isSignApplyDone(wf));
        assertFalse(MemberResultPolicy.isSignApplyDone(new JSONObject()));
    }
}
