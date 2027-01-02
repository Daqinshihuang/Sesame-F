package io.github.daqinshihuang.sesame.util;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class StealthPolicyTest {

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private static final long NOW = 1_800_000_000_000L;

    @Test
    public void markerRoundTripIsPlainDecimal() {
        long deadline = NOW + 270_000L;
        String text = StealthPolicy.formatMarker(deadline);
        assertEquals(Long.toString(deadline), text);
        assertEquals(deadline, StealthPolicy.parseMarker(text));
    }

    @Test
    public void parseMarkerRejectsTruncatedAndDirtyContent() {
        // 半截数字解析成过去时间戳，isValidMarker 必须判失效，子进程不能因此跳过隐形
        assertEquals(0L, StealthPolicy.parseMarker("1798abc"));
        assertEquals(0L, StealthPolicy.parseMarker(""));
        assertEquals(0L, StealthPolicy.parseMarker("   "));
        assertEquals(0L, StealthPolicy.parseMarker(null));
        assertEquals(0L, StealthPolicy.parseMarker("12345678901234567890"));
        assertEquals(0L, StealthPolicy.parseMarker("-1"));
        assertEquals(0L, StealthPolicy.parseMarker("0"));
        assertFalse(StealthPolicy.isValidMarker(StealthPolicy.parseMarker("1798"), NOW));
    }

    @Test
    public void validMarkerRejectsExpiredAndOverlongSpan() {
        long now = System.currentTimeMillis();
        assertTrue(StealthPolicy.isValidMarker(now + 60_000L, now));
        assertFalse(StealthPolicy.isValidMarker(now - 1L, now));
        assertFalse(StealthPolicy.isValidMarker(
                now + StealthPolicy.MAX_STEALTH_SPAN_MS + 1L, now));
    }

    @Test
    public void blanketWindowHidesUnknownContainerClass() {
        long deadline = NOW + 270_000L;
        long blanketUntil = NOW + StealthPolicy.BLANKET_WINDOW_MS;
        // 首跳容器类名还没稳定：兜底窗口内不认类名
        assertTrue(StealthPolicy.shouldHide("com.alipay.some.brandnew.HostActivity",
                deadline, blanketUntil, 0L, false, NOW));
        // 兜底窗口过后回落白名单：认不出的页面交还给用户，不再长时间隐形
        long later = blanketUntil + 1L;
        assertFalse(StealthPolicy.shouldHide("com.alipay.some.brandnew.HostActivity",
                deadline, blanketUntil, 0L, false, later));
        assertTrue(StealthPolicy.shouldHide("com.alipay.mobile.nebulax.xriver.XRiverActivity",
                deadline, blanketUntil, 0L, false, later));
    }

    @Test
    public void containerProcessKeepsBlanketForWholeMarker() {
        long deadline = NOW + 270_000L;
        long later = NOW + 200_000L;
        assertTrue(StealthPolicy.shouldHide("com.alipay.some.brandnew.HostActivity",
                deadline, StealthPolicy.BLANKET_ALWAYS, 0L, false, later));
    }

    @Test
    public void moneyAndAuthPagesAreNeverHidden() {
        long deadline = NOW + 270_000L;
        long blanketUntil = NOW + StealthPolicy.BLANKET_WINDOW_MS;
        String[] pages = {
                "com.alipay.android.phone.mobilecommon.CashierActivity",
                "com.alipay.mobile.pay.PaymentActivity",
                "com.alipay.mobile.security.PasswordActivity",
                "com.alipay.mobile.security.FingerprintActivity",
                "com.alipay.mobile.security.FaceVerifyActivity",
                "com.alipay.mobile.oauth.OauthActivity",
                "com.alipay.mobile.sms.SmsCodeActivity",
                "com.eg.android.AlipayGphone.AlipayLogin",
                "io.github.daqinshihuang.sesame.ui.miuix.MiuixMainActivity",
        };
        for (String page : pages) {
            assertTrue(page, StealthPolicy.isExcluded(page));
            assertFalse(page, StealthPolicy.shouldHide(page, deadline, blanketUntil, 0L, true, NOW));
            assertFalse(page, StealthPolicy.shouldHide(page, deadline,
                    StealthPolicy.BLANKET_ALWAYS, 0L, false, NOW));
        }
    }

    @Test
    public void armAndRunningModesOnlyMatchContainerWhitelist() {
        assertTrue(StealthPolicy.shouldHide("com.alipay.mobile.nebulax.xriver.XRiverActivity",
                0L, 0L, NOW + 1000L, false, NOW));
        assertFalse(StealthPolicy.shouldHide("com.alipay.random.OtherActivity",
                0L, 0L, NOW + 1000L, false, NOW));
        assertFalse(StealthPolicy.shouldHide("com.alipay.random.OtherActivity",
                0L, 0L, 0L, true, NOW));
        // 标记过期后不再拦截任何页面
        assertFalse(StealthPolicy.shouldHide("com.alipay.mobile.nebulax.xriver.XRiverActivity",
                NOW - 1000L, 0L, 0L, false, NOW));
    }

    @Test
    public void writeMarkerIsAtomicAndClearRemovesBothFiles() throws Exception {
        File dir = folder.getRoot();
        long deadline = NOW + 270_000L;
        assertTrue(StealthPolicy.writeMarker(dir, deadline));
        assertEquals(deadline, StealthPolicy.readMarker(dir));
        assertFalse(new File(dir, StealthPolicy.MARKER_TMP_NAME).exists());

        StealthPolicy.clearMarker(dir);
        assertEquals(0L, StealthPolicy.readMarker(dir));
        assertFalse(new File(dir, StealthPolicy.MARKER_TMP_NAME).exists());
    }

    @Test
    public void corruptedMarkerNeverCountsAsActive() throws Exception {
        File dir = folder.getRoot();
        // 旧写法直接覆盖文件，子进程有机会读到半截时间戳：这里必须判成「已结束」而不是有效
        java.nio.file.Files.write(new File(dir, StealthPolicy.MARKER_NAME).toPath(),
                "17".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        long until = StealthPolicy.readMarker(dir);
        assertFalse(StealthPolicy.isValidMarker(until, NOW));
        assertFalse(StealthPolicy.isStealthActive(until, 0L, NOW));
    }
}
