package io.github.daqinshihuang.sesame.ui.settings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

/**
 * {@link AccountSwitchPolicy} 的单元测试。
 *
 * <p>这些判定直接决定「定时切号是否触发」「锁定时段是否生效」「常态保持账号能否写入」，
 * 出错不会抛异常、只会静默不生效，所以逐条固定边界值。
 */
public class AccountSwitchPolicyTest {

    @Test
    public void clampMinutesKeepsRangeAndBounds() {
        assertEquals(0, AccountSwitchPolicy.clampMinutes(-1));
        assertEquals(0, AccountSwitchPolicy.clampMinutes(0));
        assertEquals(90, AccountSwitchPolicy.clampMinutes(90));
        assertEquals(AccountSwitchPolicy.MAX_INTERVAL_MINUTES,
                AccountSwitchPolicy.clampMinutes(AccountSwitchPolicy.MAX_INTERVAL_MINUTES));
        assertEquals(AccountSwitchPolicy.MAX_INTERVAL_MINUTES,
                AccountSwitchPolicy.clampMinutes(AccountSwitchPolicy.MAX_INTERVAL_MINUTES + 1));
    }

    @Test
    public void timePointAcceptsOnlyTwoFourSixDigitsInRange() {
        assertTrue(AccountSwitchPolicy.isValidTimePoint("00"));
        assertTrue(AccountSwitchPolicy.isValidTimePoint("23"));
        assertTrue(AccountSwitchPolicy.isValidTimePoint("2359"));
        assertTrue(AccountSwitchPolicy.isValidTimePoint("000000"));
        assertTrue(AccountSwitchPolicy.isValidTimePoint("235959"));

        assertFalse(AccountSwitchPolicy.isValidTimePoint(null));
        assertFalse(AccountSwitchPolicy.isValidTimePoint(""));
        assertFalse(AccountSwitchPolicy.isValidTimePoint("1"));
        assertFalse(AccountSwitchPolicy.isValidTimePoint("12345"));
        assertFalse(AccountSwitchPolicy.isValidTimePoint("24"));
        assertFalse(AccountSwitchPolicy.isValidTimePoint("2360"));
        assertFalse(AccountSwitchPolicy.isValidTimePoint("235960"));
        assertFalse(AccountSwitchPolicy.isValidTimePoint("12:00"));
        assertFalse(AccountSwitchPolicy.isValidTimePoint("-1"));
    }

    @Test
    public void lockWindowParsesCommonSeparatorsAndUnits() {
        assertArrayEqualsMinutes(1320, 360, AccountSwitchPolicy.parseLockWindowMinutes("2200-0600"));
        assertArrayEqualsMinutes(1320, 360, AccountSwitchPolicy.parseLockWindowMinutes("22:00-06:00"));
        assertArrayEqualsMinutes(1320, 360, AccountSwitchPolicy.parseLockWindowMinutes("22-6"));
        assertArrayEqualsMinutes(1320, 360, AccountSwitchPolicy.parseLockWindowMinutes("22~6"));
        assertArrayEqualsMinutes(360, 1320, AccountSwitchPolicy.parseLockWindowMinutes(" 0600-2200 "));

        assertNull(AccountSwitchPolicy.parseLockWindowMinutes(null));
        assertNull(AccountSwitchPolicy.parseLockWindowMinutes(""));
        assertNull(AccountSwitchPolicy.parseLockWindowMinutes("abc"));
        assertNull(AccountSwitchPolicy.parseLockWindowMinutes("-0600"));
        assertNull(AccountSwitchPolicy.parseLockWindowMinutes("2200-"));
        assertNull(AccountSwitchPolicy.parseLockWindowMinutes("2500-0600"));
        assertNull(AccountSwitchPolicy.parseLockWindowMinutes("2200-0660"));
    }

    @Test
    public void normalizeLockWindowEmitsFixedWidthText() {
        assertEquals("2200-0600", AccountSwitchPolicy.normalizeLockWindow("22:00-6:00"));
        assertEquals("2200-0600", AccountSwitchPolicy.normalizeLockWindow("22-6"));
        assertEquals("0600-2200", AccountSwitchPolicy.normalizeLockWindow("0600-2200"));
        assertEquals("", AccountSwitchPolicy.normalizeLockWindow(null));
        assertEquals("", AccountSwitchPolicy.normalizeLockWindow("坏值"));
    }

    @Test
    public void windowHandlesCrossMidnightAndBoundaries() {
        // 22:00-06:00：23:00 与 05:00 落在窗口内，10:00 不在
        assertTrue(AccountSwitchPolicy.isWithinWindow("2200-0600", 23 * 60));
        assertTrue(AccountSwitchPolicy.isWithinWindow("2200-0600", 5 * 60));
        assertFalse(AccountSwitchPolicy.isWithinWindow("2200-0600", 10 * 60));
        // 起始分钟算内、结束分钟算外（[start, end)）
        assertTrue(AccountSwitchPolicy.isWithinWindow("2200-0600", 22 * 60));
        assertFalse(AccountSwitchPolicy.isWithinWindow("2200-0600", 6 * 60));

        // 未设置或非法一律视为全天可切，避免配置写坏把切号锁死
        assertTrue(AccountSwitchPolicy.isWithinWindow(null, 10 * 60));
        assertTrue(AccountSwitchPolicy.isWithinWindow("", 10 * 60));
        assertTrue(AccountSwitchPolicy.isWithinWindow("坏值", 10 * 60));

        // 同起止视为全天
        assertTrue(AccountSwitchPolicy.isWithinWindow(600, 600, 0));
        assertTrue(AccountSwitchPolicy.isWithinWindow(600, 600, 1439));
    }

    @Test
    public void windowUsesHalfOpenIntervalWithoutCrossMidnight() {
        assertTrue(AccountSwitchPolicy.isWithinWindow(360, 1320, 720));
        assertTrue(AccountSwitchPolicy.isWithinWindow(360, 1320, 360));
        assertFalse(AccountSwitchPolicy.isWithinWindow(360, 1320, 1320));
        assertFalse(AccountSwitchPolicy.isWithinWindow(360, 1320, 359));
    }

    @Test
    public void enoughAccountsRequiresTwoEnabledAndTwoAvailable() {
        assertTrue(AccountSwitchPolicy.hasEnoughAccounts(2, 2));
        assertTrue(AccountSwitchPolicy.hasEnoughAccounts(5, 3));
        assertFalse(AccountSwitchPolicy.hasEnoughAccounts(1, 5));
        assertFalse(AccountSwitchPolicy.hasEnoughAccounts(5, 1));
        assertFalse(AccountSwitchPolicy.hasEnoughAccounts(0, 0));
    }

    @Test
    public void finalAccountUidRejectsBlankValues() {
        assertTrue(AccountSwitchPolicy.isValidFinalAccountUid("2088100000000001"));
        assertFalse(AccountSwitchPolicy.isValidFinalAccountUid(null));
        assertFalse(AccountSwitchPolicy.isValidFinalAccountUid(""));
        assertFalse(AccountSwitchPolicy.isValidFinalAccountUid("   "));

        assertTrue(AccountSwitchPolicy.invalidFinalAccountText(null).contains("null"));
        assertTrue(AccountSwitchPolicy.invalidFinalAccountText("坏值").contains("坏值"));
    }

    @Test
    public void outsideWindowOnlyAllowsReturnToFinalAccount() {
        String hold = "2088100000000001";
        String small = "2088100000000002";
        String other = "2088100000000003";

        // 时段外：当前不是保持账号、目标就是保持账号 -> 放行
        assertTrue(AccountSwitchPolicy.canSwitchOutsideWindow(small, hold, hold));
        // 时段外：当前是保持账号、目标是小号 -> 拒绝
        assertFalse(AccountSwitchPolicy.canSwitchOutsideWindow(hold, small, hold));
        // 时段外：目标不是保持账号 -> 拒绝
        assertFalse(AccountSwitchPolicy.canSwitchOutsideWindow(small, other, hold));
        // 当前已经是保持账号 -> 不需要再切
        assertFalse(AccountSwitchPolicy.canSwitchOutsideWindow(hold, hold, hold));

        // 没配保持账号或 uid 缺失时不能放开切号
        assertFalse(AccountSwitchPolicy.canSwitchOutsideWindow(small, hold, ""));
        assertFalse(AccountSwitchPolicy.canSwitchOutsideWindow(small, hold, null));
        assertFalse(AccountSwitchPolicy.canSwitchOutsideWindow(null, hold, hold));
        assertFalse(AccountSwitchPolicy.canSwitchOutsideWindow(small, null, hold));
    }

    @Test
    public void timePointMinuteOfDayParsesHoursAndMinutesOnly() {
        assertEquals(0, AccountSwitchPolicy.timePointMinuteOfDay("00"));
        assertEquals(14 * 60 + 55, AccountSwitchPolicy.timePointMinuteOfDay("1455"));
        assertEquals(14 * 60 + 59, AccountSwitchPolicy.timePointMinuteOfDay("145959"));
        assertEquals(-1, AccountSwitchPolicy.timePointMinuteOfDay("2400"));
        assertEquals(-1, AccountSwitchPolicy.timePointMinuteOfDay("12:00"));
        assertEquals(-1, AccountSwitchPolicy.timePointMinuteOfDay(null));
    }

    @Test
    public void scheduleTimesOutsideWindowRespectsHalfOpenBoundary() {
        // 1400-1500 只覆盖 14:00:00~14:59:59，结束分钟 1500 本身就算时段外
        assertEquals(Arrays.asList("1500", "1200"), AccountSwitchPolicy.scheduleTimesOutsideWindow(
                "1400-1500", Arrays.asList("1459", "1500", "1200")));
        assertEquals(Collections.emptyList(), AccountSwitchPolicy.scheduleTimesOutsideWindow(
                "1400-1500", Arrays.asList("1400", "145959")));
        // 跨零点 2200-0600：06:00 是结束分钟，算时段外
        assertEquals(Arrays.asList("0600", "1200"), AccountSwitchPolicy.scheduleTimesOutsideWindow(
                "2200-0600", Arrays.asList("2300", "0600", "1200")));
        // 时段未设置 / 非法 / 起止相同 = 全天可切；非法时间点忽略
        assertTrue(AccountSwitchPolicy.scheduleTimesOutsideWindow("", Arrays.asList("1500")).isEmpty());
        assertTrue(AccountSwitchPolicy.scheduleTimesOutsideWindow("坏值", Arrays.asList("1500")).isEmpty());
        assertTrue(AccountSwitchPolicy.scheduleTimesOutsideWindow("1400-1400", Arrays.asList("1500")).isEmpty());
        assertTrue(AccountSwitchPolicy.scheduleTimesOutsideWindow("1400-1500", Arrays.asList("bad")).isEmpty());
    }

    @Test
    public void outsideWindowWarningNamesTimesAndWindow() {
        assertEquals("", AccountSwitchPolicy.scheduleOutsideWindowWarning(
                "1400-1500", Arrays.asList("1459")));
        String warning = AccountSwitchPolicy.scheduleOutsideWindowWarning(
                "14:00-15:00", Arrays.asList("1500"));
        assertTrue(warning.contains("1500"));
        assertTrue(warning.contains("1400-1500"));
        assertTrue(warning.contains("不会触发"));
    }

    private static void assertArrayEqualsMinutes(int start, int end, int[] actual) {
        assertEquals("起止分钟", start + "," + end,
                actual == null ? "null" : actual[0] + "," + actual[1]);
    }
}
