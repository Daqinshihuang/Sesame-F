package io.github.daqinshihuang.sesame.util;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 登录态失效恢复策略验证。 */
public class LoginRecoveryPolicyTest {

    @Test
    public void notifiesAfterRepeatedFailures() {
        assertFalse(LoginRecoveryPolicy.shouldNotify(0));
        assertFalse(LoginRecoveryPolicy.shouldNotify(LoginRecoveryPolicy.NOTIFY_AFTER_ATTEMPTS - 1));
        assertTrue(LoginRecoveryPolicy.shouldNotify(LoginRecoveryPolicy.NOTIFY_AFTER_ATTEMPTS));
        assertTrue(LoginRecoveryPolicy.shouldNotify(LoginRecoveryPolicy.NOTIFY_AFTER_ATTEMPTS + 5));
    }

    @Test
    public void retryDelayIsShortAndCapped() {
        assertEquals(0L, LoginRecoveryPolicy.retryDelayMillis(-1));
        assertEquals(0L, LoginRecoveryPolicy.retryDelayMillis(0));
        assertEquals(5_000L, LoginRecoveryPolicy.retryDelayMillis(1));
        assertEquals(10_000L, LoginRecoveryPolicy.retryDelayMillis(2));
        assertEquals(LoginRecoveryPolicy.MAX_RETRY_DELAY_MS, LoginRecoveryPolicy.retryDelayMillis(12));
        assertEquals(LoginRecoveryPolicy.MAX_RETRY_DELAY_MS, LoginRecoveryPolicy.retryDelayMillis(100));
        assertFalse(LoginRecoveryPolicy.ALERT_TITLE.isEmpty());
        assertFalse(LoginRecoveryPolicy.ALERT_BODY.isEmpty());
    }
}
