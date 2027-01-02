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
        return "已提交「" + name + "」兑换，结果显示在商品卡片上";
    }

    /** 与宿主受控通道兑换窗口对齐，点击冷却不要超过宿主窗口否则误以为被吞 */
    public static final long EXCHANGE_CONTROL_WINDOW_MS = 1_000L;

    /**
     * 点击兑换前就能判定的阻塞原因；返回空串表示可以提交。
     *
     * <p>把「未到点 / 积分不足 / 今日已兑 / 待付款 / 提交中 / 冷却中」挡在广播发出之前，
     * 避免 UI 先弹「已提交」、后端再跳过，用户体感是「点了一堆却一次没成功」。
     *
     * @param state            商品今日状态（{@code MemberExchangeStatusStore.Status.state}）
     * @param effectiveHourRaw 最早开抢整点原文（{@code MemberGrabRules.effectiveHour} 的结果，空串表示不限）
     * @param nowHour          当前小时
     * @param point            商品积分价；<=0 表示未知
     * @param pointBalance     当前积分余额；<=0 表示未知
     */
    public static String exchangeBlockReason(String displayName, String state,
                                             String effectiveHourRaw, int nowHour,
                                             int point, int pointBalance,
                                             long lastAt, long now) {
        String name = displayName == null || displayName.isEmpty() ? "该商品" : displayName;
        if ("success".equals(state)) {
            return "今日已兑换「" + name + "」，无需重复兑换";
        }
        if ("queued".equals(state)) {
            return "「" + name + "」正在提交中，请稍候";
        }
        if ("pending".equals(state)) {
            return "「" + name + "」待付款或待核实到账，请在支付宝兑换记录确认";
        }
        int grabHour = parseHour(effectiveHourRaw);
        if (grabHour > 0 && nowHour >= 0 && nowHour < grabHour) {
            return grabHour + "点开抢，现在" + nowHour + "点还没开始（到点会自动参与）";
        }
        if (isCoolingDown(lastAt, now)) {
            return coolingToast(lastAt, now);
        }
        if (point > 0 && pointBalance > 0 && point > pointBalance) {
            return "积分不足：需" + point + "，现有" + pointBalance;
        }
        return "";
    }

    /** 商品卡兑换按钮的动态文案：让不可兑状态在点击前就可见，减少无效点击 */
    public static String exchangeButtonText(String state, String effectiveHourRaw, int nowHour,
                                            int point, int pointBalance) {
        if ("success".equals(state)) return "已兑换";
        if ("queued".equals(state)) return "提交中";
        if ("pending".equals(state)) return "待确认";
        int grabHour = parseHour(effectiveHourRaw);
        if (grabHour > 0 && nowHour >= 0 && nowHour < grabHour) return "未到点";
        if (point > 0 && pointBalance > 0 && point > pointBalance) return "缺积分";
        return "兑换";
    }

    /** 按钮是否处于可点击发起兑换的状态 */
    public static boolean isExchangeEnabled(String state, String effectiveHourRaw, int nowHour,
                                            int point, int pointBalance) {
        return "兑换".equals(exchangeButtonText(state, effectiveHourRaw, nowHour, point, pointBalance));
    }

    /** 混合支付提前告知：仍需放行，由用户在支付宝收银台确认 */
    public static String mixedPayNotice(int point, String yuan) {
        String cash = yuan == null || yuan.trim().isEmpty() ? "" : trimZero(yuan.trim()) + "元";
        return "该商品需" + (point > 0 ? point + "积分" : "")
                + (point > 0 && !cash.isEmpty() ? " + " : "") + cash
                + "，将调起支付宝收银台，确认付款后才算兑换成功";
    }

    public static String countSummary(int selected, int total) {
        return "已选 " + selected + " / 共 " + total;
    }

    /** 页头成本摘要：勾选后一眼看到预计积分与现金支出 */
    public static String costSummary(int selectedPoints, double selectedYuan) {
        if (selectedPoints <= 0 && selectedYuan <= 0) {
            return "";
        }
        StringBuilder sb = new StringBuilder("预计 ");
        if (selectedPoints > 0) {
            sb.append(selectedPoints).append("积分");
        }
        if (selectedYuan > 0) {
            if (selectedPoints > 0) {
                sb.append(" + ");
            }
            sb.append(trimZero(String.valueOf(selectedYuan))).append("元");
        }
        return sb.toString();
    }

    /**
     * 轮询是否可以提前结束：所有正在跟踪的商品都已出终态（成功/失败/跳过/待确认）时无需继续读盘。
     */
    public static boolean allTrackedSettled(java.util.Map<String, String> stateById,
                                            java.util.Collection<String> trackedIds) {
        if (stateById == null || trackedIds == null || trackedIds.isEmpty()) {
            return false;
        }
        for (String id : trackedIds) {
            String state = stateById.get(id);
            if (!"success".equals(state) && !"failed".equals(state)
                    && !"skipped".equals(state) && !"pending".equals(state)) {
                return false;
            }
        }
        return true;
    }

    private static int parseHour(String raw) {
        if (raw == null) {
            return 0;
        }
        try {
            int value = Integer.parseInt(raw.trim());
            return value >= 0 && value <= 23 ? value : 0;
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static String trimZero(String raw) {
        try {
            double value = Double.parseDouble(raw);
            if (value == Math.floor(value)) {
                return String.valueOf((long) value);
            }
            return new java.math.BigDecimal(raw).stripTrailingZeros().toPlainString();
        } catch (Throwable ignored) {
            return raw;
        }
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
