package io.github.daqinshihuang.sesame.model.task.antMember;

/**
 * 会员积分限量抢购的纯规则：判定是否属于整点限量商品、列表如何展示。
 *
 * <p>权益库里既有「随时可兑换」的普通商品，也有只在 10 点 / 20 点放量的限量商品。
 * 只有后者需要整点抢，列表必须过滤掉普通商品，否则勾选后到点会去撞一个本来就能兑的商品，
 * 白白占用首枪名额。这些规则抽成无 Android 依赖的静态方法，便于单元测试。
 */
public final class MemberGrabRules {

    private MemberGrabRules() {
    }

    /** 解析开抢整点；-1、空值或非法值一律返回 0（表示不限整点）。 */
    public static int grabHour(String raw) {
        if (raw == null) {
            return 0;
        }
        try {
            int value = Integer.parseInt(raw.trim());
            return (value >= 0 && value <= 23) ? value : 0;
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** 是否属于整点限量商品：只有带有效开抢整点的才需要抢。 */
    public static boolean isGrabItem(String grabHour) {
        return grabHour(grabHour) > 0;
    }

    /**
     * 解析场次原文：支持「10」「10,20」「10点/20点」等写法。
     * <p>「权益列表」「额外兑换」勾选商品后由用户选择 10 点 / 20 点，原文就按这个格式落盘；
     * 只保留 1~23 的合法整点并去重升序，非法内容一律忽略。
     */
    public static java.util.List<Integer> parseHours(String raw) {
        java.util.List<Integer> hours = new java.util.ArrayList<>();
        if (raw == null) {
            return hours;
        }
        for (String part : raw.split("[,，;；/、\\s]+")) {
            String text = part.trim().replace("点", "");
            if (text.isEmpty()) {
                continue;
            }
            int hour = grabHour(text);
            if (hour > 0 && !hours.contains(hour)) {
                hours.add(hour);
            }
        }
        java.util.Collections.sort(hours);
        return hours;
    }

    /** 场次文案：「10点」/「10点/20点」；没有任何有效场次时返回空串。 */
    public static String hoursText(String raw) {
        StringBuilder text = new StringBuilder();
        for (Integer hour : parseHours(raw)) {
            if (text.length() > 0) {
                text.append('/');
            }
            text.append(hour).append('点');
        }
        return text.toString();
    }

    /** 该商品实际参与的场次：用户勾选的优先，没勾过才回落到服务端开抢整点。 */
    public static java.util.List<Integer> candidateHours(String chosenHours, String grabHour) {
        java.util.List<Integer> hours = parseHours(chosenHours);
        return hours.isEmpty() ? parseHours(grabHour) : hours;
    }

    /** 最早场次（没有有效场次时返回 0），供「未开抢就别发请求」的判断使用。 */
    public static int earliestHour(String chosenHours, String grabHour) {
        java.util.List<Integer> hours = candidateHours(chosenHours, grabHour);
        return hours.isEmpty() ? 0 : hours.get(0);
    }

    /** 最早场次原文（如 "10"）；没有有效场次时返回空串，交给 notStartedYet / grabHour 当「不限整点」。 */
    public static String effectiveHour(String chosenHours, String grabHour) {
        int hour = earliestHour(chosenHours, grabHour);
        return hour > 0 ? String.valueOf(hour) : "";
    }

    /**
     * 是否收录进「权益列表」。
     *
     * <p>服务端的 benefitSearchV2 已经不再返回 grabHour（响应里连 hour 相关字段都没有），
     * 若继续用 {@link #isGrabItem} 过滤，整库都会因为「整点未知」被判成普通商品，列表直接空掉。
     * 因此这里把「未知」当作可能限量收录，只有明确写了不限整点（0）才排除；
     * 真正的整点匹配仍由 {@link #isGrabItem} 负责，两者不要混用。
     */
    public static boolean listInGrabList(String grabHour) {
        if (grabHour == null || grabHour.trim().isEmpty() || "-1".equals(grabHour.trim())) {
            return true;
        }
        return grabHour(grabHour) > 0;
    }

    /**
     * 开抢整点是否还没到。
     *
     * <p>服务端对未到开抢时间的商品也可能回 SUCCESS，但积分不扣、兑换记录里也没有订单，
     * 用户只看到「兑换成功」却拿不到东西。因此到点前不要发兑换请求。
     * 只拦「当前小时早于开抢整点」这一种明确情况：整点之后的补兑仍然放行，
     * 免得剩余库存被一刀切挡掉。
     */
    public static boolean notStartedYet(String grabHour, int nowHour) {
        int hour = grabHour(grabHour);
        return hour > 0 && nowHour >= 0 && nowHour < hour;
    }

    /**
     * 兑换方式：服务端给了明确策略就用它，没给就按「有没有现金价」推断。
     *
     * <p>服务端的权益详情已不再稳定返回 strategyType，继续把它当硬前提会让所有商品都被判成
     * 「详情不足」而永远不发请求。这里只把空值当成"未知"，不改变有值时的行为。
     */
    public static String exchangeType(String strategyType, String yuan) {
        if (strategyType != null) {
            String s = strategyType.trim();
            if ("POINT_PAY".equalsIgnoreCase(s)) {
                return "POINT_PAY";
            }
            if ("POINT_CASH_PAY".equalsIgnoreCase(s)) {
                return "POINT_CASH_PAY";
            }
        }
        return isPositiveAmount(yuan) ? "POINT_CASH_PAY" : "POINT_PAY";
    }

    /**
     * 场次未知的商品能否按用户配置的整点兜底。
     *
     * <p>只有一个整点都没有已知候选时才兜底：有确定场次的商品优先，避免 10 点的货被 20 点的枪打。
     */
    public static boolean fallbackEligible(String grabHour, boolean hasKnownCandidate) {
        return !hasKnownCandidate && grabHour(grabHour) <= 0;
    }

    /** 价格文案：纯积分或「积分+X元」；都解析不出时返回空串。 */
    public static String priceText(String point, String yuan) {
        int points = parsePoint(point);
        boolean cash = isPositiveAmount(yuan);
        if (points <= 0 && !cash) {
            return "";
        }
        String base = points > 0 ? points + "积分" : "";
        if (!cash) {
            return base;
        }
        return (base.isEmpty() ? "" : base + "+") + trimAmount(yuan) + "元";
    }

    /**
     * 列表展示名：名称（150积分+9.9元 · 10点）。
     * 直接带上价格和开抢整点，用户不用逐个点开就能判断值不值得抢。
     */
    public static String displayName(String name, String point, String yuan, String grabHour) {
        String title = name == null || name.trim().isEmpty() ? "" : name.trim();
        String price = priceText(point, yuan);
        String hours = hoursText(grabHour);
        StringBuilder suffix = new StringBuilder();
        if (!price.isEmpty()) {
            suffix.append(price);
        }
        if (!hours.isEmpty()) {
            if (suffix.length() > 0) {
                suffix.append(" · ");
            }
            suffix.append(hours);
        }
        return suffix.length() == 0 ? title : title + "（" + suffix + "）";
    }

    private static int parsePoint(String raw) {
        if (raw == null) {
            return 0;
        }
        try {
            return Math.max(0, Integer.parseInt(raw.trim()));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** 金额是否为正：空值、0、0.00 都按「纯积分」处理。 */
    public static boolean isPositiveAmount(String raw) {
        String text = trimAmount(raw);
        if (text.isEmpty()) {
            return false;
        }
        try {
            return Double.parseDouble(text) > 0;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    /** 去掉没有意义的尾随 0：9.90 → 9.9，10.00 → 10。 */
    private static String trimAmount(String raw) {
        if (raw == null) {
            return "";
        }
        String text = raw.trim();
        if (text.isEmpty() || "null".equalsIgnoreCase(text)) {
            return "";
        }
        try {
            double value = Double.parseDouble(text);
            if (value == Math.floor(value)) {
                return String.valueOf((long) value);
            }
            return new java.math.BigDecimal(text).stripTrailingZeros().toPlainString();
        } catch (NumberFormatException e) {
            return text;
        }
    }
}
