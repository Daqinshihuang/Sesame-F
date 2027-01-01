package io.github.daqinshihuang.sesame.util;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** 常驻通知健康判定与前台服务重试策略验证（覆盖国产 ROM 典型失效场景）。 */
public class NotificationHealthPolicyTest {

    @Test
    public void isOurNotificationMatchesIdTagAndPackage() {
        assertTrue(NotificationHealthPolicy.isOurNotification(
                9901, "sesame-f", "com.eg.android.AlipayGphone",
                9901, "sesame-f", "com.eg.android.AlipayGphone"));
        // 前台服务槽位 tag 为 null
        assertTrue(NotificationHealthPolicy.isOurNotification(
                9901, null, "com.eg.android.AlipayGphone",
                9901, null, "com.eg.android.AlipayGphone"));
        // ROM 可能不返回包名，此时按 id+tag 判定
        assertTrue(NotificationHealthPolicy.isOurNotification(
                9901, "sesame-f", null,
                9901, "sesame-f", "com.eg.android.AlipayGphone"));
        assertFalse(NotificationHealthPolicy.isOurNotification(
                9901, "other-tag", "com.eg.android.AlipayGphone",
                9901, "sesame-f", "com.eg.android.AlipayGphone"));
        assertFalse(NotificationHealthPolicy.isOurNotification(
                9901, null, "com.eg.android.AlipayGphone",
                9901, "sesame-f", "com.eg.android.AlipayGphone"));
        assertFalse(NotificationHealthPolicy.isOurNotification(
                9901, "sesame-f", "com.other.app",
                9901, "sesame-f", "com.eg.android.AlipayGphone"));
        assertFalse(NotificationHealthPolicy.isOurNotification(
                9902, "sesame-f", "com.eg.android.AlipayGphone",
                9901, "sesame-f", "com.eg.android.AlipayGphone"));
    }

    @Test
    public void foregroundRetryBacksOff() {
        assertEquals(NotificationHealthPolicy.FOREGROUND_RETRY_BASE_MS,
                NotificationHealthPolicy.foregroundRetryDelay(0));
        assertEquals(NotificationHealthPolicy.FOREGROUND_RETRY_BASE_MS,
                NotificationHealthPolicy.foregroundRetryDelay(1));
        assertEquals(NotificationHealthPolicy.FOREGROUND_RETRY_BASE_MS * 2,
                NotificationHealthPolicy.foregroundRetryDelay(2));
        assertEquals(NotificationHealthPolicy.FOREGROUND_RETRY_BASE_MS * 8,
                NotificationHealthPolicy.foregroundRetryDelay(99));
    }

    @Test
    public void candidateForegroundTypesPreferDeclaredAndAlwaysIncludeFallback() {
        int declared = NotificationHealthPolicy.TYPE_DATA_SYNC | (1 << 1);
        int[] types = NotificationHealthPolicy.candidateForegroundTypes(declared);
        assertNotNull(types);
        assertTrue(types.length >= 2);
        assertEquals(1 << 1, types[0]);
        assertEquals(NotificationHealthPolicy.TYPE_DATA_SYNC, types[1]);
        assertEquals(NotificationHealthPolicy.TYPE_SPECIAL_USE, types[types.length - 1]);

        int[] fallback = NotificationHealthPolicy.candidateForegroundTypes(0);
        assertEquals(2, fallback.length);
        assertEquals(NotificationHealthPolicy.TYPE_DATA_SYNC, fallback[0]);
        assertEquals(NotificationHealthPolicy.TYPE_SPECIAL_USE, fallback[1]);
    }

    @Test
    public void selfHealIntervalThrottlesAndCaps() {
        assertEquals(NotificationHealthPolicy.PERMISSION_BLOCKED_INTERVAL_MS,
                NotificationHealthPolicy.selfHealInterval(
                        NotificationHealthPolicy.Problem.PERMISSION_DISABLED, true, 0));
        assertEquals(NotificationHealthPolicy.PERMISSION_BLOCKED_INTERVAL_MS,
                NotificationHealthPolicy.selfHealInterval(
                        NotificationHealthPolicy.Problem.CHANNEL_DISABLED, true, 0));
        assertEquals(NotificationHealthPolicy.SELF_HEAL_INTERVAL_MS,
                NotificationHealthPolicy.selfHealInterval(
                        NotificationHealthPolicy.Problem.ABSENT, true, 0));
        assertTrue("前台服务降级时应放宽巡检，减少空转",
                NotificationHealthPolicy.selfHealInterval(
                        NotificationHealthPolicy.Problem.ABSENT, false, 0)
                        > NotificationHealthPolicy.SELF_HEAL_INTERVAL_MS);
        assertTrue(NotificationHealthPolicy.selfHealInterval(
                NotificationHealthPolicy.Problem.ABSENT, true, 2)
                > NotificationHealthPolicy.SELF_HEAL_INTERVAL_MS);
        assertEquals(NotificationHealthPolicy.SELF_HEAL_MAX_INTERVAL_MS,
                NotificationHealthPolicy.selfHealInterval(
                        NotificationHealthPolicy.Problem.ABSENT, true, 100));
    }

    @Test
    public void problemTextExplainsEveryProblem() {
        for (NotificationHealthPolicy.Problem p : NotificationHealthPolicy.Problem.values()) {
            if (p == NotificationHealthPolicy.Problem.NONE) {
                assertEquals("", NotificationHealthPolicy.problemText(p));
            } else {
                assertFalse("每种可见性问题都应给出用户可读提示: " + p,
                        NotificationHealthPolicy.problemText(p).isEmpty());
            }
        }
        assertEquals("", NotificationHealthPolicy.problemText(null));
    }
}
