package io.github.daqinshihuang.sesame.model.task.antMember;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.json.JSONObject;
import org.junit.After;
import org.junit.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 会员兑换状态存储的纯逻辑单测：订单号提取与脱敏、重复记录判定、今日文案、有货判定与跨进程序列化。
 *
 * <p>落盘依赖 FileUtil（需要 Android 环境），单测只覆盖不读盘的纯逻辑部分。
 */
public class MemberExchangeStatusStoreTest {

    @After
    public void tearDown() {
        MemberExchangeStatusStore.clear();
    }

    @Test
    public void extractTradeNoCoversTopLevelAndNestedData() {
        JSONObject top = new JSONObject();
        try {
            top.put("orderId", "20270102000123456789");
        } catch (Throwable ignored) {
        }
        assertEquals("20270102000123456789", MemberExchangeStatusStore.extractTradeNo(top));

        JSONObject nested = new JSONObject();
        try {
            nested.put("data", new JSONObject().put("bizOrderNo", "BIZ-998877"));
        } catch (Throwable ignored) {
        }
        assertEquals("BIZ-998877", MemberExchangeStatusStore.extractTradeNo(nested));

        JSONObject zero = new JSONObject();
        try {
            zero.put("tradeNo", "0");
            zero.put("orderNo", "");
        } catch (Throwable ignored) {
        }
        assertEquals("", MemberExchangeStatusStore.extractTradeNo(zero));
        assertEquals("", MemberExchangeStatusStore.extractTradeNo(null));
    }

    @Test
    public void maskTradeNoKeepsTailOnly() {
        // 状态文件落在跨进程共享目录：落盘与展示都只保留后四位
        assertEquals("…6789", MemberExchangeStatusStore.maskTradeNo("20270102000123456789"));
        assertEquals("A123", MemberExchangeStatusStore.maskTradeNo("A123"));
        assertEquals("", MemberExchangeStatusStore.maskTradeNo(null));
        assertEquals("", MemberExchangeStatusStore.maskTradeNo("  "));
    }

    @Test
    public void isDuplicateOnlyWithinWindowAndSameContent() {
        long now = 1798882500000L;
        MemberExchangeStatusStore.Status failed = status("b1", "咖啡",
                MemberExchangeStatusStore.STATE_FAILED, "已抢光", "", now);
        assertTrue(MemberExchangeStatusStore.isDuplicate(failed,
                status("b1", "咖啡", MemberExchangeStatusStore.STATE_FAILED, "已抢光", "",
                        now + 500L)));
        // 超过去重窗口
        assertFalse(MemberExchangeStatusStore.isDuplicate(failed,
                status("b1", "咖啡", MemberExchangeStatusStore.STATE_FAILED, "已抢光", "",
                        now + MemberExchangeStatusStore.DEDUP_WINDOW_MS + 1L)));
        // 状态或文案变化不走去重
        assertFalse(MemberExchangeStatusStore.isDuplicate(failed,
                status("b1", "咖啡", MemberExchangeStatusStore.STATE_SUCCESS, "已抢光", "", now)));
        assertFalse(MemberExchangeStatusStore.isDuplicate(failed,
                status("b1", "咖啡", MemberExchangeStatusStore.STATE_FAILED, "已下架", "", now)));
    }

    @Test
    public void describesOnlyTodaySuccessAndFailureReasons() {
        long now = System.currentTimeMillis();
        MemberExchangeStatusStore.Status success = status("b1", "咖啡",
                MemberExchangeStatusStore.STATE_SUCCESS, "消耗 99 积分",
                MemberExchangeStatusStore.maskTradeNo("ORDER20270102000123456789"), now);
        String today = MemberExchangeStatusStore.describeToday(success);
        assertTrue(today.contains("今日已兑换"));
        // 单号只保留后四位，完整单号不出现在卡片上
        assertTrue(today.contains("…6789"));
        assertFalse(today.contains("23456789"));
        assertTrue(MemberExchangeStatusStore.isSuccessToday(success));

        assertTrue(MemberExchangeStatusStore.describeToday(status("b2", "咖啡",
                MemberExchangeStatusStore.STATE_FAILED, "积分不足", "", now))
                .contains("兑换失败：积分不足"));
        assertTrue(MemberExchangeStatusStore.describeToday(status("b3", "咖啡",
                MemberExchangeStatusStore.STATE_QUEUED, "正在提交兑换", "", now))
                .contains("提交兑换中"));
        assertTrue(MemberExchangeStatusStore.describeToday(status("b4", "咖啡",
                MemberExchangeStatusStore.STATE_PENDING, "收银台已调起，待付款", "", now))
                .contains("待付款"));
        assertTrue(MemberExchangeStatusStore.describeRecord(status("b5", "咖啡",
                MemberExchangeStatusStore.STATE_SKIPPED, "今日已兑换", "", now))
                .contains("跳过：今日已兑换"));

        // 昨天的成功记录既不在卡片上显示，也不算今日已兑换
        long yesterday = now - 2L * 24 * 3600 * 1000L;
        MemberExchangeStatusStore.Status old = status("b6", "咖啡",
                MemberExchangeStatusStore.STATE_SUCCESS, "消耗 9 积分", "", yesterday);
        assertEquals("", MemberExchangeStatusStore.describeToday(old));
        assertFalse(MemberExchangeStatusStore.isSuccessToday(old));
        assertNull(MemberExchangeStatusStore.latest("missing"));
    }

    /** 「有货」筛选：今天已兑过、或最近结果是售罄类终态的商品算没货；没记录与隔天结果一律按有货。 */
    @Test
    public void looksAvailableExcludesExchangedAndSoldOutOnly() {
        long now = System.currentTimeMillis();
        assertTrue(MemberExchangeStatusStore.looksAvailable(null));
        assertFalse(MemberExchangeStatusStore.looksAvailable(status("b1", "咖啡",
                MemberExchangeStatusStore.STATE_SUCCESS, "消耗 9 积分", "…1234", now)));
        assertFalse(MemberExchangeStatusStore.looksAvailable(status("b2", "咖啡",
                MemberExchangeStatusStore.STATE_FAILED, "已抢光", "", now)));
        assertFalse(MemberExchangeStatusStore.looksAvailable(status("b3", "咖啡",
                MemberExchangeStatusStore.STATE_FAILED, "已下架", "", now)));
        assertTrue(MemberExchangeStatusStore.looksAvailable(status("b4", "咖啡",
                MemberExchangeStatusStore.STATE_FAILED, "系统繁忙", "", now)));
        assertTrue(MemberExchangeStatusStore.looksAvailable(status("b5", "咖啡",
                MemberExchangeStatusStore.STATE_QUEUED, "正在提交兑换", "", now)));
        long yesterday = now - 2L * 24 * 3600 * 1000L;
        assertTrue(MemberExchangeStatusStore.looksAvailable(status("b6", "咖啡",
                MemberExchangeStatusStore.STATE_SUCCESS, "消耗 9 积分", "…5678", yesterday)));
    }

    @Test
    public void snapshotRoundTripKeepsLatestAndHistory() {
        long now = System.currentTimeMillis();
        Map<String, MemberExchangeStatusStore.Status> latest =
                new LinkedHashMap<String, MemberExchangeStatusStore.Status>();
        latest.put("b1", status("b1", "咖啡", MemberExchangeStatusStore.STATE_SUCCESS,
                "消耗 99 积分", "…O1", now));
        List<MemberExchangeStatusStore.Status> history = new ArrayList<>();
        history.add(status("b1", "咖啡", MemberExchangeStatusStore.STATE_SUCCESS, "消耗 99 积分", "…O1", now));
        history.add(status("b2", "视频会员", MemberExchangeStatusStore.STATE_FAILED, "已下架", "", now + 1));

        String raw = MemberExchangeStatusStore.serialize(latest, history);
        assertTrue(raw.contains("b1"));
        assertTrue(raw.contains("tradeNo"));

        MemberExchangeStatusStore.restoreSnapshot(raw);
        Map<String, MemberExchangeStatusStore.Status> restored = MemberExchangeStatusStore.latestMap();
        assertEquals(1, restored.size());
        assertEquals(MemberExchangeStatusStore.STATE_SUCCESS, restored.get("b1").state);
        assertEquals("…O1", restored.get("b1").tradeNo);
        assertEquals(2, MemberExchangeStatusStore.recent(10).size());
        assertEquals("b2", MemberExchangeStatusStore.recent(10).get(0).benefitId);
        assertTrue(MemberExchangeStatusStore.describeRecord(restored.get("b1")).contains("成功"));

        // 历史上限：超出部分按先进先出截掉
        List<MemberExchangeStatusStore.Status> many = new ArrayList<>();
        for (int i = 0; i < MemberExchangeStatusStore.MAX_HISTORY + 5; i++) {
            many.add(status("benefit-" + i, "商品" + i,
                    MemberExchangeStatusStore.STATE_SUCCESS, "消耗 1 积分", "", now + i));
        }
        MemberExchangeStatusStore.restoreSnapshot(
                MemberExchangeStatusStore.serialize(latest, many));
        assertEquals(MemberExchangeStatusStore.MAX_HISTORY,
                MemberExchangeStatusStore.recent(1000).size());
        assertEquals("benefit-" + (MemberExchangeStatusStore.MAX_HISTORY + 4),
                MemberExchangeStatusStore.recent(1).get(0).benefitId);
        assertNotNull(MemberExchangeStatusStore.stateText(MemberExchangeStatusStore.STATE_SKIPPED));
    }

    private static MemberExchangeStatusStore.Status status(String benefitId, String name, String state,
                                                          String message, String tradeNo, long at) {
        return new MemberExchangeStatusStore.Status(benefitId, name, state, message, tradeNo,
                MemberExchangeStatusStore.dayKey(at), at);
    }
}
