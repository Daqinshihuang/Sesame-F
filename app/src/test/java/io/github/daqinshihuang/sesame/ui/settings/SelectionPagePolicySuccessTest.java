package io.github.daqinshihuang.sesame.ui.settings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import io.github.daqinshihuang.sesame.model.task.antMember.MemberExchangeRequestBuilder;
import io.github.daqinshihuang.sesame.model.task.antMember.MemberGrabRules;
import io.github.daqinshihuang.sesame.model.task.antMember.MemberResultPolicy;

/** 会员兑换成功率与界面高效化纯逻辑回归测试（无 Android 依赖）。 */
public class SelectionPagePolicySuccessTest {

    @Test
    public void exchangeSuccessAcceptsMemberStyleReceipts() throws Exception {
        assertTrue(MemberResultPolicy.isExchangeSuccess(new JSONObject("{\"success\":true}")));
        assertTrue(MemberResultPolicy.isExchangeSuccess(
                new JSONObject("{\"resultCode\":\"SUCCESS\",\"desc\":\"提交成功\"}")));
        assertTrue(MemberResultPolicy.isExchangeSuccess(
                new JSONObject("{\"isSuccess\":true,\"pointBalance\":1200}")));
        assertTrue(MemberResultPolicy.isExchangeSuccess(
                new JSONObject("{\"code\":\"100000000\"}")));
        assertTrue(MemberResultPolicy.isExchangeSuccess(
                new JSONObject("{\"success\":true,\"desc\":\"已兑换\"}")));
        assertTrue(MemberResultPolicy.isExchangeSuccess(
                new JSONObject("{\"success\":false,\"data\":{\"resultCode\":\"100\"}}")));
    }

    @Test
    public void exchangeSuccessRejectsBusinessFailuresEvenWithSuccessFlag() throws Exception {
        assertFalse(MemberResultPolicy.isExchangeSuccess(new JSONObject("{\"success\":true,\"desc\":\"兑换失败\"}")));
        assertFalse(MemberResultPolicy.isExchangeSuccess(new JSONObject("{\"success\":true,\"desc\":\"积分不足\"}")));
        assertFalse(MemberResultPolicy.isExchangeSuccess(
                new JSONObject("{\"success\":true,\"desc\":\"未到开抢时间\"}")));
        assertFalse(MemberResultPolicy.isExchangeSuccess(
                new JSONObject("{\"success\":true,\"resultCode\":\"1009\"}")));
        assertFalse(MemberResultPolicy.isExchangeSuccess(
                new JSONObject("{\"resultCode\":\"QUOTA_FULL\",\"desc\":\"已抢光\"}")));
        assertFalse(MemberResultPolicy.isExchangeSuccess(
                new JSONObject("{\"resultCode\":\"PARAM_ILLEGAL\"}")));
        assertFalse(MemberResultPolicy.isExchangeSuccess(null));
    }

    @Test
    public void blockReasonCoversAllPredictableFailures() {
        long now = 1_000_000L;
        assertEquals("今日已兑换「咖啡券」，无需重复兑换",
                SelectionPagePolicy.exchangeBlockReason("咖啡券", "success", "", 10, 100, 5000, 0, now));
        assertTrue(SelectionPagePolicy.exchangeBlockReason("咖啡券", "queued", "", 10, 100, 5000, 0, now)
                .contains("正在提交中"));
        assertTrue(SelectionPagePolicy.exchangeBlockReason("咖啡券", "pending", "", 10, 100, 5000, 0, now)
                .contains("待付款"));
        assertEquals("10点开抢，现在9点还没开始（到点会自动参与）",
                SelectionPagePolicy.exchangeBlockReason("咖啡券", null, "10", 9, 100, 5000, 0, now));
        assertTrue(SelectionPagePolicy.exchangeBlockReason("咖啡券", null, "", 10, 100, 5000, now - 1_000L, now)
                .contains("兑换请求过于频繁"));
        assertEquals("积分不足：需1000，现有200",
                SelectionPagePolicy.exchangeBlockReason("咖啡券", null, "", 10, 1000, 200, 0, now));
        assertEquals("",
                SelectionPagePolicy.exchangeBlockReason("咖啡券", null, "10", 10, 1000, 2000, 0, now));
        // 余额未知时不要误判积分不足，交给宿主按需核实
        assertEquals("",
                SelectionPagePolicy.exchangeBlockReason("咖啡券", null, "10", 10, 1000, -1, 0, now));
        // 整点已过、当前场次早于下一场时放行，与后端 notStartedYet 口径一致
        assertFalse(MemberGrabRules.notStartedYet("10", 15));
    }

    @Test
    public void buttonTextReflectsActionableState() {
        assertEquals("已兑换", SelectionPagePolicy.exchangeButtonText("success", "10", 10, 100, 5000));
        assertEquals("提交中", SelectionPagePolicy.exchangeButtonText("queued", "10", 10, 100, 5000));
        assertEquals("待确认", SelectionPagePolicy.exchangeButtonText("pending", "10", 10, 100, 5000));
        assertEquals("未到点", SelectionPagePolicy.exchangeButtonText(null, "10", 9, 100, 5000));
        assertEquals("缺积分", SelectionPagePolicy.exchangeButtonText(null, "10", 10, 1000, 200));
        assertEquals("兑换", SelectionPagePolicy.exchangeButtonText(null, "10", 10, 100, 5000));
        assertTrue(SelectionPagePolicy.isExchangeEnabled(null, "10", 10, 100, 5000));
        assertFalse(SelectionPagePolicy.isExchangeEnabled(null, "10", 9, 100, 5000));
    }

    @Test
    public void costAndSettledHelpers() {
        assertEquals("预计 1200积分 + 9.9元", SelectionPagePolicy.costSummary(1200, 9.9));
        assertEquals("预计 9元", SelectionPagePolicy.costSummary(0, 9.0));
        assertEquals("", SelectionPagePolicy.costSummary(0, 0));
        assertTrue(SelectionPagePolicy.mixedPayNotice(19999, "9.9").contains("调起支付宝收银台"));

        Map<String, String> states = new HashMap<>();
        states.put("a", "success");
        states.put("b", "failed");
        Set<String> tracked = new HashSet<>(Arrays.asList("a", "b"));
        assertTrue(SelectionPagePolicy.allTrackedSettled(states, tracked));
        states.put("c", "queued");
        assertFalse(SelectionPagePolicy.allTrackedSettled(states, Arrays.asList("a", "b", "c")));
        assertFalse(SelectionPagePolicy.allTrackedSettled(states, Collections.<String>emptyList()));
    }

    @Test
    public void exchangeArgsNeverCollideWithinSameMillisecond() throws Exception {
        long sameMillis = 1_700_000_000_000L;
        String nonce = "fixed-nonce";
        String a = MemberExchangeRequestBuilder.buildExchangeArgs(
                "BENEFIT-A", "ITEM-A", "POINT_PAY", "", "10.5.0", sameMillis, nonce);
        String b = MemberExchangeRequestBuilder.buildExchangeArgs(
                "BENEFIT-B", "ITEM-B", "POINT_PAY", "", "10.5.0", sameMillis, nonce);
        String c = MemberExchangeRequestBuilder.buildExchangeArgs(
                "BENEFIT-A", "ITEM-A", "POINT_PAY", "", "10.5.0", sameMillis, "another-nonce");

        JSONObject oa = new JSONArray(a).getJSONObject(0);
        JSONObject ob = new JSONArray(b).getJSONObject(0);
        JSONObject oc = new JSONArray(c).getJSONObject(0);
        assertNotEquals(oa.getString("requestId"), ob.getString("requestId"));
        assertNotEquals(oa.getString("requestId"), oc.getString("requestId"));
        assertTrue(oa.getString("requestId").startsWith("requestId" + sameMillis));
        assertEquals("POINT_PAY", oa.getString("exchangeType"));
        assertEquals("510100", oa.getString("cityCode"));
        assertEquals("SID:|5", oa.getString("requestSourceInfo"));
        assertEquals("a159.b52659", oa.getJSONObject("sourcePassMap").getString("innerSource"));
        assertEquals("POINT_CASH_PAY", new JSONArray(MemberExchangeRequestBuilder.buildExchangeArgs(
                "B1", "I1", "", "9.9", "10.5.0", sameMillis, nonce)).getJSONObject(0).getString("exchangeType"));
    }

    @Test
    public void exchangeArgsEscapeUnsafeCharacters() throws Exception {
        String raw = MemberExchangeRequestBuilder.buildExchangeArgs(
                "id\"bad\\", "item\"x", "POINT_PAY", "", "10.5.0", 1_700_000_000_000L, "n1");
        JSONObject body = new JSONArray(raw).getJSONObject(0);
        assertEquals("id\"bad\\", body.getString("benefitId"));
        assertEquals("item\"x", body.getString("itemId"));
    }
}
