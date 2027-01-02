package io.github.daqinshihuang.sesame.model.task.antMember;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 会员积分权益库「10 点 / 20 点限量抢购」抓取策略（纯规则，无 Android 依赖）。
 *
 * <p>常规推荐流与固定历史 ID 只能覆盖常驻商品，限时放量商品通常由运营活动位投放，
 * 且只在活动开始前后出现。本策略提供三件事：
 * <ol>
 *   <li>识别导航/活动标题里的限时抢购入口与开抢整点；</li>
 *   <li>给不同抓取来源配置合理的翻页深度，避免只翻前 2 页就收手；</li>
 *   <li>在 10 点 / 20 点前补拉一次库，避免「每天只拉一次、活动还没上架就错过」。</li>
 * </ol>
 */
public final class MemberCrawlPolicy {

    /** 从活动文案里提取整点：必须紧跟「点 / 时 / :00」，避免把「100 积分」「满 20 减」误当场次。 */
    private static final Pattern HOUR_PATTERN =
            Pattern.compile("(?<!\\d)([1-9]|1\\d|2[0-3])\\s*(?:点|时|[:：]\\s*00)");

    private MemberCrawlPolicy() {
    }

    /** 限时抢购定向搜索词：补足推荐流与固定关键词覆盖不到的活动商品。 */
    public static List<String> limitedSaleKeywords() {
        List<String> list = new ArrayList<>();
        list.add("限量抢购");
        list.add("限时抢购");
        list.add("整点抢");
        list.add("10点抢购");
        list.add("20点抢购");
        list.add("积分抢购");
        return Collections.unmodifiableList(list);
    }

    /** 导航/活动文案是否像「限时抢购 / 整点放量」入口。 */
    public static boolean isLimitedSaleText(String text) {
        if (text == null || text.trim().isEmpty()) {
            return false;
        }
        String s = text.trim();
        return s.contains("限时") || s.contains("限量") || s.contains("整点")
                || s.contains("抢购") || s.contains("秒杀") || s.contains("放量")
                || s.contains("开抢") || s.contains("抢兑");
    }

    /** 从文案提取开抢整点，去重升序返回（如 "10,20"）；提取不到返回空串。 */
    public static String parseHoursFromText(String text) {
        if (text == null || text.trim().isEmpty()) {
            return "";
        }
        Set<Integer> hours = new LinkedHashSet<>();
        Matcher m = HOUR_PATTERN.matcher(text);
        while (m.find()) {
            try {
                int hour = Integer.parseInt(m.group(1));
                if (hour >= 1 && hour <= 23) {
                    hours.add(hour);
                }
            } catch (NumberFormatException ignored) {
                // 正则已限定 1~23，正常不会走到
            }
        }
        if (hours.isEmpty()) {
            return "";
        }
        List<Integer> sorted = new ArrayList<>(hours);
        Collections.sort(sorted);
        StringBuilder sb = new StringBuilder();
        for (Integer hour : sorted) {
            if (sb.length() > 0) {
                sb.append(',');
            }
            sb.append(hour);
        }
        return sb.toString();
    }

    /** 合并「服务端/用户已记录场次」与「活动文案识别场次」，保留两者、去重升序。 */
    public static String mergeHours(String existing, String detected) {
        Set<Integer> hours = new LinkedHashSet<>(MemberGrabRules.parseHours(existing));
        hours.addAll(MemberGrabRules.parseHours(detected));
        if (hours.isEmpty()) {
            return "";
        }
        List<Integer> sorted = new ArrayList<>(hours);
        Collections.sort(sorted);
        StringBuilder sb = new StringBuilder();
        for (Integer hour : sorted) {
            if (sb.length() > 0) {
                sb.append(',');
            }
            sb.append(hour);
        }
        return sb.toString();
    }

    /** 不同抓取来源的翻页深度：常规推荐流翻深一点，专区/闪蝶给足 8 页。 */
    public static int crawlPages(String source) {
        if (source == null) {
            return 5;
        }
        switch (source) {
            case "naviFlow":
                return 1;
            case "zone":
            case "shandie":
            case "fallback":
                return 8;
            case "flow":
                return 5;
            case "filter":
                return 2;
            default:
                return 5;
        }
    }

    /** 是否属于整点限量场次（10 / 20 点）。 */
    public static boolean isLimitedSaleHour(int hour) {
        return hour == 10 || hour == 20;
    }

    /**
     * 当前小时是否落在场次补拉窗口：场次前一小时到场次本小时。
     * 例如 9 点或 10 点都会补拉一次 10 点活动商品，20 点同理。
     */
    public static boolean inRefreshWindow(int nowHour, int targetHour) {
        return nowHour == targetHour - 1 || nowHour == targetHour;
    }
}
