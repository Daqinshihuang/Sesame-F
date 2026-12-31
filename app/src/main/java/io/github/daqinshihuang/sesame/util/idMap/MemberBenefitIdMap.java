package io.github.daqinshihuang.sesame.util.idMap;

import java.util.Collections;
import java.util.Map;

import io.github.daqinshihuang.sesame.util.FileUtil;

public class MemberBenefitIdMap {

    private static final StringMapStore STORE = new StringMapStore(FileUtil::getMemberBenefitIdMapFile);
    private static final StringMapStore DETAIL_STORE = new StringMapStore(FileUtil::getMemberBenefitDetailMapFile);
    private static final String SEP = "|";

    public static Map<String, String> getMap() {
        return STORE.getMap();
    }

    public static Map<String, String> getDetailMap() {
        return Collections.unmodifiableMap(DETAIL_STORE.getMap());
    }

    public static void add(String key, String value) {
        STORE.add(key, value);
    }

    public static void remove(String key) {
        STORE.remove(key);
        DETAIL_STORE.remove(key);
    }

    public static void load(String userId) {
        STORE.load(userId);
        DETAIL_STORE.load(userId);
    }

    public static boolean save(String userId) {
        return STORE.save(userId) & DETAIL_STORE.save(userId);
    }

    public static void clear() {
        STORE.clear();
        DETAIL_STORE.clear();
    }

    public static void addBenefitDetail(String benefitId, String name, String itemId, String strategyType,
                                        String point, String yuan, String grabHour, String pic) {
        if (benefitId == null || benefitId.isEmpty()) {
            return;
        }
        if (name != null && !name.isEmpty()) {
            String oldName = STORE.get(benefitId);
            if (oldName == null || oldName.isEmpty()) {
                STORE.add(benefitId, name);
            }
        }
        DETAIL_STORE.add(benefitId, safe(itemId) + SEP + safe(strategyType) + SEP + safe(point)
                + SEP + safe(yuan) + SEP + safe(keepKnownGrabHour(benefitId, grabHour)) + SEP + safe(pic));
    }

    /**
     * 新详情里没带场次时沿用已记录的整点。
     * <p>服务端经常不返回 grabHour，如果每刷一次详情就把已认到的 20 点冲成「未知」，
     * 这件商品会退化成「每个配置整点都兜底尝试」，在 10 点等错误场次反复出手。
     */
    private static String keepKnownGrabHour(String benefitId, String grabHour) {
        if (parseGrabHour(grabHour) > 0) {
            return grabHour;
        }
        String old = getGrabHour(benefitId);
        return parseGrabHour(old) > 0 ? old : grabHour;
    }

    private static int parseGrabHour(String raw) {
        try {
            return Integer.parseInt(String.valueOf(raw).trim());
        } catch (Throwable ignored) {
            return -1;
        }
    }

    public static String getRealName(String benefitId) {
        return benefitId == null ? null : STORE.get(benefitId);
    }

    public static String getBenefitId(String name) {
        if (name == null) {
            return null;
        }
        for (Map.Entry<String, String> entry : STORE.getMap().entrySet()) {
            if (name.equals(entry.getValue())) {
                return entry.getKey();
            }
        }
        return null;
    }

    public static String searchBenefitByKeyword(String keyword) {
        if (keyword == null || keyword.isEmpty()) {
            return null;
        }
        for (Map.Entry<String, String> entry : STORE.getMap().entrySet()) {
            String name = entry.getValue();
            if (name != null && name.contains(keyword)) {
                return entry.getKey();
            }
        }
        return null;
    }

    public static String getItemId(String benefitId) {
        return detailPart(benefitId, 0);
    }

    public static String getStrategyType(String benefitId) {
        return detailPart(benefitId, 1);
    }

    public static String getPoint(String benefitId) {
        return detailPart(benefitId, 2);
    }

    public static String getYuan(String benefitId) {
        return detailPart(benefitId, 3);
    }

    public static String getGrabHour(String benefitId) {
        return detailPart(benefitId, 4);
    }

    public static String getPic(String benefitId) {
        return detailPart(benefitId, 5);
    }

    private static String detailPart(String benefitId, int index) {
        if (benefitId == null) {
            return "";
        }
        String detail = DETAIL_STORE.get(benefitId);
        if (detail == null || detail.isEmpty()) {
            return "";
        }
        String[] parts = detail.split("\\|", -1);
        return index < parts.length ? parts[index] : "";
    }

    private static String safe(String value) {
        return value == null ? "" : value.replace(SEP, "");
    }

}