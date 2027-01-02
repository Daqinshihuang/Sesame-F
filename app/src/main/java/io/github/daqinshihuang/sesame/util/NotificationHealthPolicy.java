package io.github.daqinshihuang.sesame.util;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * 常驻通知健康判定与前台服务重试策略（纯逻辑，无 Android 依赖）。
 *
 * <p>把「通知是否真的属于本模块」「权限/渠道被关时怎么降频」「前台服务失败后何时重试」
 * 从 NotificationUtil 中拆出来，便于单测覆盖国产 ROM 上的典型失效场景。
 */
public final class NotificationHealthPolicy {

    /** 通知可见性问题；NONE 表示一切正常。 */
    public enum Problem {
        NONE,
        /** 宿主 App 的通知总开关被用户关闭（Android 7+ POST_NOTIFICATIONS） */
        PERMISSION_DISABLED,
        /** 常驻通知渠道被用户单独关闭（IMPORTANCE_NONE） */
        CHANNEL_DISABLED,
        /** 前台服务类型不被宿主清单/系统接受，当前退回普通通知 */
        FOREGROUND_UNAVAILABLE,
        /** 权限正常但通知被 ROM 清理，等待自愈补发 */
        ABSENT
    }

    /** 前台服务失败后的基础重试间隔：30 分钟，按失败次数退避到 2 小时。 */
    public static final long FOREGROUND_RETRY_BASE_MS = 30L * 60_000L;
    /** 权限/渠道被关时的巡检间隔：不再每 20 秒空转重发，5 分钟查一次用户是否重新开启。 */
    public static final long PERMISSION_BLOCKED_INTERVAL_MS = 5L * 60_000L;
    public static final long SELF_HEAL_INTERVAL_MS = 10_000L;
    public static final long SELF_HEAL_MAX_INTERVAL_MS = 60_000L;

    public static final int TYPE_DATA_SYNC = 1 << 3;
    public static final int TYPE_SPECIAL_USE = 1 << 30;

    private NotificationHealthPolicy() {
    }

    /**
     * 判断活跃通知是否就是本模块的常驻通知。
     *
     * <p>不能只比 id：同源模块共享宿主包名，且前台服务槽位 tag 为 null、普通通知槽位带 tag，
     * 只比 id 会把别家通知误认成自己的，导致自愈停止补发。
     *
     * @param expectedTag 当前发布模式对应的 tag（前台模式为 null，普通模式为模块 tag）
     * @param pkg         通知的发布包名；ROM 返回 null/空串时仅按 id+tag 判定
     */
    public static boolean isOurNotification(int activeId, String activeTag, String activePkg,
                                            int expectedId, String expectedTag, String expectedPkg) {
        if (activeId != expectedId) {
            return false;
        }
        if (!sameTag(activeTag, expectedTag)) {
            return false;
        }
        return activePkg == null || activePkg.isEmpty()
                || expectedPkg == null || expectedPkg.isEmpty()
                || expectedPkg.equals(activePkg);
    }

    private static boolean sameTag(String a, String b) {
        if (a == null || a.isEmpty()) {
            return b == null || b.isEmpty();
        }
        return a.equals(b);
    }

    /** 前台服务失败后的退避间隔：30 / 60 / 120 分钟。 */
    public static long foregroundRetryDelay(int failures) {
        int n = failures <= 1 ? 1 : Math.min(failures, 4);
        return FOREGROUND_RETRY_BASE_MS * (1L << (n - 1));
    }

    /**
     * 前台服务类型候选：优先宿主清单为该 Service 声明的类型，再补常见类型兜底。
     *
     * @param declaredMask 宿主清单声明的 foregroundServiceType 位掩码；0 表示读不到
     */
    public static int[] candidateForegroundTypes(int declaredMask) {
        Set<Integer> out = new LinkedHashSet<>();
        if (declaredMask > 0) {
            for (int bit = 0; bit < 31; bit++) {
                int type = 1 << bit;
                if ((declaredMask & type) != 0) {
                    out.add(type);
                }
            }
        }
        out.add(TYPE_DATA_SYNC);
        out.add(TYPE_SPECIAL_USE);
        int[] arr = new int[out.size()];
        int i = 0;
        for (Integer v : out) {
            arr[i++] = v;
        }
        return arr;
    }

    /** 自愈巡检间隔：被权限/渠道挡住时降频，前台降级时放宽，连续补发失败按倍数退避。 */
    public static long selfHealInterval(Problem visibility, boolean foregroundAvailable, int misses) {
        long delay;
        if (visibility == Problem.PERMISSION_DISABLED || visibility == Problem.CHANNEL_DISABLED) {
            // 这类只能等用户去设置里打开，维持 5 分钟一查，不受自愈退避上限（1 分钟）压缩
            return PERMISSION_BLOCKED_INTERVAL_MS;
        }
        if (foregroundAvailable) {
            delay = SELF_HEAL_INTERVAL_MS;
        } else {
            delay = 60_000L;
        }
        for (int i = 0; i < misses && delay < SELF_HEAL_MAX_INTERVAL_MS; i++) {
            delay <<= 1;
        }
        return Math.min(delay, SELF_HEAL_MAX_INTERVAL_MS);
    }

    /** 面向用户的状态说明，供模块 App 内提示与日志使用。 */
    public static String problemText(Problem problem) {
        if (problem == null) {
            return "";
        }
        switch (problem) {
            case PERMISSION_DISABLED:
                return "支付宝通知权限已关闭，常驻通知无法显示，请在系统设置中开启";
            case CHANNEL_DISABLED:
                return "「芝麻粒-F 常驻通知」渠道已关闭，请在支付宝通知设置中开启";
            case FOREGROUND_UNAVAILABLE:
                return "宿主前台服务类型受限，已退回普通常驻通知，被清理后会自动补发";
            case ABSENT:
                return "常驻通知缺失，正在自动补发";
            default:
                return "";
        }
    }
}
