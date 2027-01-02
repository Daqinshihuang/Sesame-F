package io.github.daqinshihuang.sesame.model.task.antForest;

import org.junit.Test;

import static org.junit.Assert.*;

/** 蹲点重试：错误分类、重试上限、延迟下限与上限。 */
public class ForestRetryPolicyTest {

    @Test
    public void classifiesErrors() {
        assertEquals(ForestRetryPolicy.Kind.PROTECT, ForestRetryPolicy.classify("账号受保护"));
        assertEquals(ForestRetryPolicy.Kind.PROTECT, ForestRetryPolicy.classify("Account BANNED"));
        assertEquals(ForestRetryPolicy.Kind.FREQUENT, ForestRetryPolicy.classify("操作太频繁"));
        assertEquals(ForestRetryPolicy.Kind.FREQUENT, ForestRetryPolicy.classify("系统忙1004"));
        assertEquals(ForestRetryPolicy.Kind.NETWORK, ForestRetryPolicy.classify("网络异常"));
        assertEquals(ForestRetryPolicy.Kind.NETWORK, ForestRetryPolicy.classify("Network timeout"));
        assertEquals(ForestRetryPolicy.Kind.UNKNOWN, ForestRetryPolicy.classify("其他错误"));
        assertEquals(ForestRetryPolicy.Kind.UNKNOWN, ForestRetryPolicy.classify(null));
    }

    @Test
    public void protectNeverRetries() {
        assertFalse(ForestRetryPolicy.shouldRetry(0, "账号受保护", 1000L));
        assertFalse(ForestRetryPolicy.shouldRetry(0, "banned", 1000L));
    }

    @Test
    public void retryLimitsByKind() {
        assertTrue(ForestRetryPolicy.shouldRetry(0, "网络异常", 1000L));
        assertTrue(ForestRetryPolicy.shouldRetry(2, "网络异常", 1000L));
        assertFalse(ForestRetryPolicy.shouldRetry(3, "网络异常", 1000L)); // 达到上限
        assertTrue(ForestRetryPolicy.shouldRetry(1, "频繁", 1000L));
        assertFalse(ForestRetryPolicy.shouldRetry(2, "频繁", 1000L)); // 频繁最多 2 次
    }

    @Test
    public void expiredTargetStopsRetry() {
        assertFalse(ForestRetryPolicy.shouldRetry(0, "网络异常", -1L));
    }

    @Test
    public void delayHasFloorAndCeiling() {
        for (int i = 0; i < 3; i++) {
            long d = ForestRetryPolicy.retryDelayMs(i, "网络异常");
            assertTrue("网络延迟不低于基础值的 2 倍", d >= 3_000L * 2);
            long f = ForestRetryPolicy.retryDelayMs(i, "频繁");
            assertTrue(f >= 3_000L * 3);
            assertTrue(f <= ForestRetryPolicy.MAX_DELAY_MS);
        }
    }

    @Test
    public void delayNeverNegative() {
        long d = ForestRetryPolicy.retryDelayMs(-5, null);
        assertTrue(d >= 3_000L);
    }
}
