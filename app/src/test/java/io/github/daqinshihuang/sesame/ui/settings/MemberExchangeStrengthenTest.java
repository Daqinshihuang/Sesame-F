package io.github.daqinshihuang.sesame.ui.settings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.json.JSONObject;
import org.junit.Test;

import io.github.daqinshihuang.sesame.model.task.antMember.MemberResultPolicy;

/** 会员积分兑换补强包纯逻辑回归测试（无 Android 依赖）。 */
public class MemberExchangeStrengthenTest {

    @Test
    public void nestedFailureTextIsRejectedEvenWithSuccessFlag() throws Exception {
        assertFalse(MemberResultPolicy.isExchangeSuccess(
                new JSONObject("{\"success\":true,\"data\":{\"desc\":\"兑换失败\"}}")));
        assertFalse(MemberResultPolicy.isExchangeSuccess(
                new JSONObject("{\"resultCode\":\"SUCCESS\",\"data\":{\"resultDesc\":\"库存不足\"}}")));
        assertFalse(MemberResultPolicy.isExchangeSuccess(
                new JSONObject("{\"success\":true,\"result\":{\"memo\":\"未到开抢时间\"}}")));
        assertFalse(MemberResultPolicy.isExchangeSuccess(
                new JSONObject("{\"resultCode\":\"SUCCESS\",\"result\":{\"errorMessage\":\"系统繁忙\"}}")));
        // 正常嵌套成功与原有成功口径不回归
        assertTrue(MemberResultPolicy.isExchangeSuccess(
                new JSONObject("{\"success\":true,\"data\":{\"orderId\":\"202601010001\"}}")));
        assertTrue(MemberResultPolicy.isExchangeSuccess(
                new JSONObject("{\"success\":true,\"data\":{\"pointBalance\":1200}}")));
        assertTrue(MemberResultPolicy.isExchangeSuccess(
                new JSONObject("{\"success\":false,\"data\":{\"resultCode\":\"100\"}}")));
    }

    @Test
    public void terminalFailureBlocksAndRetryableAllows() {
        long now = 1_000_000L;
        String terminal = SelectionPagePolicy.exchangeBlockReason(
                "咖啡券", "failed", "积分不足：需1000，现有200", "", 10, 1000, 5000, 0, now);
        assertTrue(terminal.contains("今日不可再兑"));
        assertTrue(terminal.contains("积分不足"));
        assertTrue(SelectionPagePolicy.exchangeBlockReason(
                "咖啡券", "failed", "权益库未收录", "", 10, 100, 5000, 0, now)
                .contains("今日不可再兑"));
        assertTrue(SelectionPagePolicy.exchangeBlockReason(
                "咖啡券", "failed", "10点开抢，未到时间", "", 10, 100, 5000, 0, now)
                .contains("今日不可再兑"));
        // 可重试失败不拦：空回包 / 未扣减 / 繁忙都应允许再点
        assertEquals("", SelectionPagePolicy.exchangeBlockReason(
                "咖啡券", "failed", "服务端未返回结果，稍后可重试", "", 10, 100, 5000, 0, now));
        assertEquals("", SelectionPagePolicy.exchangeBlockReason(
                "咖啡券", "failed", "回执成功但积分未扣减", "", 10, 100, 5000, 0, now));
        assertEquals("", SelectionPagePolicy.exchangeBlockReason(
                "咖啡券", "failed", "连续失败已暂停，稍后再试", "", 10, 100, 5000, 0, now));
        // 旧签名（无 message）保持兼容
        assertEquals("", SelectionPagePolicy.exchangeBlockReason(
                "咖啡券", "failed", "", 10, 100, 5000, 0, now));
    }

    @Test
    public void buttonTextAndEnabledDistinguishTerminalFromRetry() {
        assertEquals("不可兑", SelectionPagePolicy.exchangeButtonText(
                "failed", "权益库未收录", "", 10, 100, 5000));
        assertFalse(SelectionPagePolicy.isExchangeEnabled(
                "failed", "权益库未收录", "", 10, 100, 5000));
        assertEquals("重试", SelectionPagePolicy.exchangeButtonText(
                "failed", "服务端未返回结果，稍后可重试", "", 10, 100, 5000));
        assertTrue(SelectionPagePolicy.isExchangeEnabled(
                "failed", "服务端未返回结果，稍后可重试", "", 10, 100, 5000));
        // 缺积分与未到点优先于「重试」文案
        assertEquals("缺积分", SelectionPagePolicy.exchangeButtonText(
                "failed", "服务端未返回结果，稍后可重试", "", 10, 1000, 200));
        assertEquals("未到点", SelectionPagePolicy.exchangeButtonText(
                "failed", "服务端未返回结果，稍后可重试", "10", 9, 100, 5000));
        // 旧签名保持兼容：未知失败原因视为可重试
        assertEquals("重试", SelectionPagePolicy.exchangeButtonText("failed", "", 10, 100, 5000));
        assertTrue(SelectionPagePolicy.isExchangeEnabled("failed", "", 10, 100, 5000));
    }

    @Test
    public void balanceSummaryShowsOnlyKnownBalance() {
        assertEquals("", SelectionPagePolicy.balanceSummary(-1));
        assertEquals("当前积分 1200", SelectionPagePolicy.balanceSummary(1200));
        assertEquals("当前积分 0", SelectionPagePolicy.balanceSummary(0));
    }
}
