package io.github.daqinshihuang.sesame.ui.settings;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 多号切换（配置 → 功能 → 多号切换）纯函数判定与文案单一来源。
 *
 * <p>时间格式、锁定时段、间隔上下限、最少可切账号数等规则原先散落在
 * {@code AccountSwitchConfig}、{@code AccountSwitchIntervalModelField}、
 * {@code AccountSwitchController} 与界面层，容易出现「配置层允许、界面层拒绝」
 * 或「写盘入参非法却报保存成功」的漂移。这里收敛为无 Android 依赖的纯函数，
 * 便于配置层、字段层与单元测试共用同一套判定。
 */
public final class AccountSwitchPolicy {

    /** 切号等待 / 轮次间隔上限（分钟） */
    public static final int MAX_INTERVAL_MINUTES = 24 * 60;
    /** 自动切号所需的最少可用账号数 */
    public static final int MIN_SWITCHABLE_ACCOUNTS = 2;

    private AccountSwitchPolicy() {
    }

    /** 把间隔钳制到 [0, 24*60] */
    public static int clampMinutes(int minutes) {
        if (minutes < 0) {
            return 0;
        }
        return Math.min(minutes, MAX_INTERVAL_MINUTES);
    }

    /**
     * 校验定时时间点：仅接受 2/4/6 位纯数字（HH / HHmm / HHmmss），
     * 且时 ∈ [0,23]、分 ∈ [0,59]、秒 ∈ [0,59]。
     */
    public static boolean isValidTimePoint(String time) {
        if (time == null) {
            return false;
        }
        int length = time.length();
        if (length != 2 && length != 4 && length != 6) {
            return false;
        }
        for (int i = 0; i < length; i++) {
            char c = time.charAt(i);
            if (c < '0' || c > '9') {
                return false;
            }
        }
        try {
            int hour = Integer.parseInt(time.substring(0, 2));
            int minute = length >= 4 ? Integer.parseInt(time.substring(2, 4)) : 0;
            int second = length == 6 ? Integer.parseInt(time.substring(4, 6)) : 0;
            return hour <= 23 && minute <= 59 && second <= 59;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    /**
     * 把锁定时段解析成 [起始分钟, 结束分钟]；支持 {@code 2200-0600}、
     * {@code 22:00-06:00}、{@code 22-6}，分隔符可为 {@code -} 或 {@code ~}。
     * 格式非法返回 {@code null}，由调用方按「全天可切」兜底，避免配置写坏把切号锁死。
     */
    public static int[] parseLockWindowMinutes(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return null;
        }
        String text = raw.trim();
        int separator = text.indexOf('-');
        if (separator < 0) {
            separator = text.indexOf('~');
        }
        if (separator <= 0 || separator >= text.length() - 1) {
            return null;
        }
        int start = parseMinuteOfDay(text.substring(0, separator));
        int end = parseMinuteOfDay(text.substring(separator + 1));
        if (start < 0 || end < 0) {
            return null;
        }
        return new int[]{start, end};
    }

    /** 解析 HH / HHmm / HH:mm / HH:mm:ss 为当天分钟数；非法返回 -1（兼容中文冒号） */
    private static int parseMinuteOfDay(String raw) {
        if (raw == null) {
            return -1;
        }
        String text = raw.trim().replace(":", "").replace("：", "");
        if (text.isEmpty() || text.length() > 4) {
            return -1;
        }
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c < '0' || c > '9') {
                return -1;
            }
        }
        int hour;
        int minute;
        if (text.length() <= 2) {
            hour = Integer.parseInt(text);
            minute = 0;
        } else if (text.length() == 3) {
            hour = Integer.parseInt(text.substring(0, 1));
            minute = Integer.parseInt(text.substring(1));
        } else {
            hour = Integer.parseInt(text.substring(0, 2));
            minute = Integer.parseInt(text.substring(2));
        }
        if (hour > 23 || minute > 59) {
            return -1;
        }
        return hour * 60 + minute;
    }

    /** 把锁定时段规格化为 {@code HHMM-HHMM}；非法输入返回空串 */
    public static String normalizeLockWindow(String raw) {
        int[] window = parseLockWindowMinutes(raw);
        if (window == null) {
            return "";
        }
        return String.format(Locale.ROOT, "%02d%02d-%02d%02d",
                window[0] / 60, window[0] % 60, window[1] / 60, window[1] % 60);
    }

    /** 指定分钟是否落在锁定时段内；未设置、起止相同或格式非法一律视为全天可切 */
    public static boolean isWithinWindow(String window, int minuteOfDay) {
        int[] parsed = parseLockWindowMinutes(window);
        return parsed == null || isWithinWindow(parsed[0], parsed[1], minuteOfDay);
    }

    /** 指定分钟是否落在 [start, end) 内；支持跨零点（如 22:00-06:00） */
    public static boolean isWithinWindow(int start, int end, int minuteOfDay) {
        if (start == end) {
            return true;
        }
        if (start < end) {
            return minuteOfDay >= start && minuteOfDay < end;
        }
        return minuteOfDay >= start || minuteOfDay < end;
    }

    /**
     * 锁定时段外是否放行本次切号：只允许从非常态保持账号切回常态保持账号，
     * 去小号或其它账号仍拒绝。
     * <p>未配置常态保持账号、当前账号或目标账号为空时一律不放行，
     * 避免配置缺失时把锁定时段整体放开。
     */
    public static boolean canSwitchOutsideWindow(String currentUid, String targetUid,
                                                 String finalAccountUid) {
        if (!isValidFinalAccountUid(finalAccountUid)) {
            return false;
        }
        String hold = finalAccountUid.trim();
        String current = currentUid == null ? "" : currentUid.trim();
        String target = targetUid == null ? "" : targetUid.trim();
        if (current.isEmpty() || target.isEmpty()) {
            return false;
        }
        return !current.equals(hold) && target.equals(hold);
    }

    /**
     * 把定时时间点（HH / HHmm / HHmmss）换算成当天分钟数（只看时、分，秒向下一分钟截断）；
     * 格式非法返回 -1。
     */
    public static int timePointMinuteOfDay(String timePoint) {
        if (!isValidTimePoint(timePoint)) {
            return -1;
        }
        int hour = Integer.parseInt(timePoint.substring(0, 2));
        int minute = timePoint.length() >= 4 ? Integer.parseInt(timePoint.substring(2, 4)) : 0;
        return hour * 60 + minute;
    }

    /**
     * 找出不在切号锁定时段内的定时切号时间点（按原配置顺序返回原始写法）。
     * <p>锁定时段未设置、格式非法或起止相同视为全天可切，返回空列表；非法时间点跳过。
     * 边界与 {@link #isWithinWindow(int, int, int)} 一致：时段左闭右开，结束分钟本身算时段外。
     */
    public static List<String> scheduleTimesOutsideWindow(String lockWindow, List<String> times) {
        List<String> outside = new ArrayList<>();
        if (times == null || times.isEmpty()) {
            return outside;
        }
        int[] window = parseLockWindowMinutes(lockWindow);
        if (window == null || window[0] == window[1]) {
            return outside;
        }
        for (String time : times) {
            int minuteOfDay = timePointMinuteOfDay(time);
            if (minuteOfDay < 0) {
                continue;
            }
            if (!isWithinWindow(window[0], window[1], minuteOfDay)) {
                outside.add(time);
            }
        }
        return outside;
    }

    /** 定时切号时间点落在锁定时段外的提示文案；没有冲突返回空串 */
    public static String scheduleOutsideWindowWarning(String lockWindow, List<String> times) {
        List<String> outside = scheduleTimesOutsideWindow(lockWindow, times);
        if (outside.isEmpty()) {
            return "";
        }
        String normalized = normalizeLockWindow(lockWindow);
        return "定时切号时间点 " + String.join("、", outside)
                + " 不在切号锁定时段 " + (normalized.isEmpty() ? lockWindow : normalized)
                + " 内，到点不会触发（时段结束分钟本身不算在时段内）";
    }

    /** 是否具备自动切号的最低账号条件 */
    public static boolean hasEnoughAccounts(int enabledCount, int availableCount) {
        return enabledCount >= MIN_SWITCHABLE_ACCOUNTS
                && availableCount >= MIN_SWITCHABLE_ACCOUNTS;
    }

    /** 常态保持账号 uid 是否可作为新值写入 */
    public static boolean isValidFinalAccountUid(String raw) {
        return raw != null && !raw.trim().isEmpty();
    }

    /** 常态保持账号 uid 非法时的留痕文案 */
    public static String invalidFinalAccountText(String raw) {
        return "常态保持账号值非法，已拒绝保存：" + (raw == null ? "null" : raw);
    }
}
