package io.github.daqinshihuang.sesame.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import org.junit.Test;

import java.util.Arrays;
import java.util.Calendar;
import java.util.List;

/** 云备份：多时间解析、下次触发时间与设备名文件名解析规则。 */
public class CloudBackupTest {

    @Test
    public void normalizesMultipleDailyTimes() {
        assertEquals(Arrays.asList("08:30", "12:30", "23:30"),
                CloudBackupScheduler.normalizeDailyTimes("8:30, 12:30,23:30"));
        // 中文逗号、重复时间、乱序都能规范化
        assertEquals(Arrays.asList("08:05", "21:00"),
                CloudBackupScheduler.normalizeDailyTimes("21:00，8:5, 08:05"));
        assertNull(CloudBackupScheduler.normalizeDailyTimes(""));
        assertNull(CloudBackupScheduler.normalizeDailyTimes("25:00"));
        assertNull(CloudBackupScheduler.normalizeDailyTimes("8:30,abc"));
    }

    @Test
    public void picksNearestUpcomingTrigger() {
        Calendar base = Calendar.getInstance();
        base.set(2026, Calendar.JANUARY, 1, 10, 0, 0);
        base.set(Calendar.MILLISECOND, 0);
        long now = base.getTimeInMillis();
        List<String> times = Arrays.asList("08:30", "12:30", "23:30");

        Long noon = CloudBackupScheduler.nextTriggerAt(times, now);
        assertNotNull(noon);
        Calendar expected = Calendar.getInstance();
        expected.set(2026, Calendar.JANUARY, 1, 12, 30, 0);
        expected.set(Calendar.MILLISECOND, 0);
        assertEquals(expected.getTimeInMillis(), noon.longValue());

        // 当天最后一个时间已过，下一次应是次日最早时间
        Calendar late = Calendar.getInstance();
        late.set(2026, Calendar.JANUARY, 1, 23, 45, 0);
        late.set(Calendar.MILLISECOND, 0);
        Long nextDay = CloudBackupScheduler.nextTriggerAt(times, late.getTimeInMillis());
        assertNotNull(nextDay);
        Calendar expectedNext = Calendar.getInstance();
        expectedNext.set(2026, Calendar.JANUARY, 2, 8, 30, 0);
        expectedNext.set(Calendar.MILLISECOND, 0);
        assertEquals(expectedNext.getTimeInMillis(), nextDay.longValue());
    }

    @Test
    public void sanitizesDeviceNameAndParsesFromFileName() {
        assertEquals("", CloudBackupManager.sanitizeDeviceName(""));
        assertEquals("主力机", CloudBackupManager.sanitizeDeviceName("  主力机  "));
        assertEquals("主力-机_测试_", CloudBackupManager.sanitizeDeviceName("主力 机/测试:*?"));
        assertEquals(24, CloudBackupManager.sanitizeDeviceName("abcdefghijklmnopqrstuvwxyz").length());

        assertEquals("", CloudBackupManager.parseDeviceName("sesame-backup-2026-12-21.zip"));
        assertEquals("", CloudBackupManager.parseDeviceName("sesame-backup-2026-12-21_233000.zip"));
        assertEquals("主力机", CloudBackupManager.parseDeviceName("sesame-backup-2026-12-21-主力机.zip"));
        assertEquals("主力机", CloudBackupManager.parseDeviceName("sesame-backup-2026-12-21_233000-主力机.zip"));
    }
}
