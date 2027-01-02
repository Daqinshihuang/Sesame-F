package io.github.daqinshihuang.sesame.ui.settings;

import java.util.Locale;

/**
 * 四级选择页（SELECT* 字段）策略：
 * - 全局配置页保存后应发 reloadConfig，而不是带 userId="global" 的 restart（宿主没有该账号）；
 * - SELECT_AND_COUNT_ONE 未选中任何项时不应写入空 key；
 * - 兑换冷却中提示应说明还需等待多久，而不是与事实相反的「兑换请求已发送」；
 * - 列表页需要计数、仅看已选与别名搜索（权益库真实名称）。
 */
public final class SelectionPagePolicy {

    public static final long EXCHANGE_COOLDOWN_MS = 3000L;

    private SelectionPagePolicy() {
    }

    /** SELECT_AND_COUNT_ONE 只在确实选了 id 时才写 KVNode */
    public static boolean shouldWriteSingleKey(String id) {
        return id != null && !id.trim().isEmpty();
    }

    /** 保存成功后要发给宿主的指令：默认模板(null) 不发；全局页发 reloadConfig；其它账号发 restart */
    public static String hostCommand(String userId) {
        if (userId == null) return null;
        if ("global".equals(userId)) return "reloadConfig";
        return "restart";
    }

    /** 指令附带的账号：reloadConfig 不带账号（重载当前账号并重新叠加全局层） */
    public static String hostTargetUserId(String userId) {
        if (userId == null) return null;
        return "global".equals(userId) ? null : userId;
    }

    public static boolean needsRestart(String userId) {
        return userId != null && !"global".equals(userId);
    }

    public static boolean isCoolingDown(long lastAt, long now) {
        return lastAt > 0L && now - lastAt < EXCHANGE_COOLDOWN_MS;
    }

    public static long cooldownRemainingSeconds(long lastAt, long now) {
        if (!isCoolingDown(lastAt, now)) return 0L;
        long remain = EXCHANGE_COOLDOWN_MS - (now - lastAt);
        return Math.max(1L, (remain + 999L) / 1000L);
    }

    public static String coolingToast(long lastAt, long now) {
        return "兑换请求过于频繁，请 " + cooldownRemainingSeconds(lastAt, now) + " 秒后再试";
    }

    public static String exchangeSentToast(String displayName) {
        String name = displayName == null || displayName.isEmpty() ? "该商品" : displayName;
        return "已请求兑换「" + name + "」，结果显示在商品卡片上";
    }

    public static String countSummary(int selected, int total) {
        return "已选 " + selected + " / 共 " + total;
    }

    public static String emptySelectedHint() {
        return "还没有勾选任何项";
    }

    /** 名称 / ID / 别名（权益库真实名称）任一包含关键字即命中，忽略大小写 */
    public static boolean matchesSearch(String query, String name, String id, String... aliases) {
        if (query == null || query.trim().isEmpty()) return true;
        String q = query.trim();
        if (contains(name, q)) return true;
        if (contains(id, q)) return true;
        if (aliases != null) {
            for (String alias : aliases) {
                if (contains(alias, q)) return true;
            }
        }
        return false;
    }

    private static boolean contains(String text, String q) {
        return text != null && text.toLowerCase(Locale.ROOT).contains(q.toLowerCase(Locale.ROOT));
    }
}
