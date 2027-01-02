package io.github.daqinshihuang.sesame.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Map;

import io.github.daqinshihuang.sesame.util.idMap.UserIdMap;

public class ServerGuardTest {
    private static final String METHOD = "com.alipay.antfarm.receiveFarmTaskAward";
    private static final String NORMAL = "[{\"requestType\":\"NORMAL\",\"source\":\"H5\"}]";
    private static final String RPC = "[{\"requestType\":\"RPC\",\"source\":\"H5\"}]";
    private static final String BUSY = "{\"success\":false,\"resultCode\":\"102\",\"memo\":\"服务器正在开小差\"}";

    private Field uidField;
    private Object originalUid;
    private Map<String, Long> until;
    private Map<String, String> bodies;

    @Before
    @SuppressWarnings("unchecked")
    public void setUp() throws Exception {
        uidField = UserIdMap.class.getDeclaredField("currentUid");
        uidField.setAccessible(true);
        originalUid = uidField.get(null);
        until = (Map<String, Long>) staticField("INTERFACE_UNTIL");
        bodies = (Map<String, String>) staticField("INTERFACE_BODY");
        until.clear();
        bodies.clear();
        // 验证事件的进程级状态：保证用例之间不互相带证据
        Field episode = ServerGuard.class.getDeclaredField("captchaEpisode");
        episode.setAccessible(true);
        episode.set(null, "");
        Field auto = ServerGuard.class.getDeclaredField("captchaAuto");
        auto.setAccessible(true);
        auto.set(null, ServerGuard.CaptchaAuto.UNKNOWN);
        Field reason = ServerGuard.class.getDeclaredField("captchaAutoReason");
        reason.setAccessible(true);
        reason.set(null, "");
    }

    @After
    public void tearDown() throws Exception {
        until.clear();
        bodies.clear();
        uidField.set(null, originalUid);
    }

    @Test
    public void busyCooldownIsScopedByAccountAndRequestType() throws Exception {
        long now = System.currentTimeMillis();
        setUid("account-a");
        String key = ServerGuard.busyKey(METHOD, NORMAL);
        until.put(key, now + 60_000L);
        bodies.put(key, BUSY);

        assertEquals(key, activeKey(NORMAL, now));
        assertNull("RPC 抽抽乐不应复用 NORMAL 饲料领奖冷却", activeKey(RPC, now));

        setUid("account-b");
        assertNull("其它账号不应继承账号 A 的 102 冷却", activeKey(NORMAL, now));
    }

    @Test
    public void legacyGlobalBusyIsIgnoredButThrottleStillBlocks() throws Exception {
        long now = System.currentTimeMillis();
        setUid("account-a");
        until.put(METHOD, now + 60_000L);
        bodies.put(METHOD, BUSY);
        assertNull(activeKey(NORMAL, now));

        bodies.put(METHOD, "{\"success\":false,\"error\":1009,\"errorMessage\":\"人气太旺啦\"}");
        assertEquals(METHOD, activeKey(NORMAL, now));
    }

    @Test
    public void replayMarkerOnlyChangesReturnedCopy() throws Exception {
        String replay = ServerGuard.replayBody(BUSY);

        assertTrue(ServerGuard.isReplay(new JSONObject(replay)));
        assertFalse(ServerGuard.isReplay(new JSONObject(BUSY)));
        assertFalse(BUSY.contains("serverGuardReplay"));
    }

    /**
     * #54 追加复验：自动验证结果只能用在它自己那次验证上。
     * <p>离线复现顺序：接口 A 记录自动验证成功 → 同一进程内接口 B 首次要求验证 →
     * B 的文案却写「验证已在支付宝内自动完成」。
     */
    @Test
    public void captchaResultDoesNotLeakToAnotherInterface() {
        ServerGuard.beginVerifyEpisode("com.alipay.antfarm.finishTask");
        ServerGuard.noteCaptchaAuto(true, "自动验证成功");

        // 同一接口的下一次验证提示消费这次证据
        assertTrue(ServerGuard.verifyFollowUpTip().contains("验证已在支付宝内自动完成"));
        // 只消费一次：之后没有新证据就只说冷却
        assertTrue(ServerGuard.verifyFollowUpTip().contains("该接口到期自动重试"));

        // 换接口的首次验证：不得沿用 A 的成功结果，也不得沿用 A 的失败原因
        ServerGuard.noteCaptchaAuto(false, "CaptchaDialogUtil 无可构造方式");
        ServerGuard.beginVerifyEpisode("com.alipay.antfarm.doFarmTask");
        String tip = ServerGuard.verifyFollowUpTip();
        assertFalse(tip.contains("已在支付宝内自动完成"));
        assertFalse(tip.contains("自动过验证当前不可用"));
        assertTrue(tip.contains("该接口到期自动重试"));
    }

    /** 没有可关联的验证事件时，自动验证结果不写进文案（属于上一次验证，张冠李戴）。 */
    @Test
    public void captchaResultWithoutVerifyEpisodeIsIgnored() {
        ServerGuard.noteCaptchaAuto(true, "自动验证成功");
        assertFalse(ServerGuard.verifyFollowUpTip().contains("自动完成"));
    }

    private String activeKey(String requestData, long now) throws Exception {
        Method method = ServerGuard.class.getDeclaredMethod("activeKey", String.class, String.class, long.class);
        method.setAccessible(true);
        return (String) method.invoke(null, METHOD, requestData, now);
    }

    private void setUid(String uid) throws Exception {
        uidField.set(null, uid);
    }

    private static Object staticField(String name) throws Exception {
        Field field = ServerGuard.class.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(null);
    }
}
