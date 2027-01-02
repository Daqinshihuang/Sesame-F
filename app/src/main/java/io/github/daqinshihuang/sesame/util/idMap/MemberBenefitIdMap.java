package io.github.daqinshihuang.sesame.util.idMap;

import java.util.Collections;
import java.util.Map;

import io.github.daqinshihuang.sesame.util.FileUtil;

public class MemberBenefitIdMap {

    private static final StringMapStore STORE = new StringMapStore(FileUtil::getMemberBenefitIdMapFile);
    private static final StringMapStore DETAIL_STORE = new StringMapStore(FileUtil::getMemberBenefitDetailMapFile);
    /** 用户选的场次单独存一份：服务端刷新详情会整行重写明细，混在一起会被覆盖掉。 */
    private static final StringMapStore HOURS_STORE = new StringMapStore(FileUtil::getMemberBenefitGrabHoursMapFile);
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
        HOURS_STORE.remove(key);
    }

    public static void load(String userId) {
        STORE.load(userId);
        DETAIL_STORE.load(userId);
        HOURS_STORE.load(userId);
    }

    public static boolean save(String userId) {
        // 场次单独由 saveChosenHours 落盘：注入进程刷新权益库时也要保存，不能把 App 进程刚写的场次覆盖掉
        return STORE.save(userId) & DETAIL_STORE.save(userId);
    }

    /** 只落盘用户选的场次（配置页确认弹框后调用）。 */
    public static boolean saveChosenHours(String userId) {
        return HOURS_STORE.save(userId);
    }

    /** 重新从磁盘读场次：注入进程每轮取候选前调用一次，才能拿到 App 进程刚写入的选择。 */
    public static void reloadChosenHours(String userId) {
        HOURS_STORE.load(userId);
    }

    public static void clear() {
        STORE.clear();
        DETAIL_STORE.clear();
        HOURS_STORE.clear();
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

    /**
     * 把从活动/商品文案里识别到的开抢整点合并进详情行，不覆盖已有场次。
     *
     * <p>服务端已不再稳定返回 grabHour，限时抢购入口的名称/标题里往往还带着「10点 / 20点」。
     * 合并后 UI 的 10/20 点筛选、预热候选的场次匹配都能正确使用这些新抓到的商品。
     */
    public static void mergeGrabHours(String benefitId, String detectedHours) {
        if (benefitId == null || benefitId.isEmpty()
                || detectedHours == null || detectedHours.trim().isEmpty()) {
            return;
        }
        String detail = DETAIL_STORE.get(benefitId);
        if (detail == null || detail.isEmpty()) {
            return;
        }
        String[] parts = detail.split("\\|", -1);
        String[] full = new String[6];
        for (int i = 0; i < full.length; i++) {
            full[i] = i < parts.length ? parts[i] : "";
        }
        String merged = io.github.daqinshihuang.sesame.model.task.antMember.MemberCrawlPolicy
                .mergeHours(full[4], detectedHours);
        if (merged.isEmpty() || merged.equals(full[4])) {
            return;
        }
        full[4] = merged;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < full.length; i++) {
            if (i > 0) {
                sb.append(SEP);
            }
            sb.append(safe(full[i]));
        }
        DETAIL_STORE.add(benefitId, sb.toString());
    }

    private static int parseGrabHour(String raw) {
        try {
            return Integer.parseInt(String.valueOf(raw).trim());
        } catch (Throwable ignored) {
            return -1;
        }
    }

    /** 用户在「权益列表 / 额外兑换」里给该商品选的场次（如 10,20）；没选过返回空串。 */
    public static String getChosenHours(String benefitId) {
        if (benefitId == null) {
            return "";
        }
        String hours = HOURS_STORE.get(benefitId);
        return hours == null ? "" : hours;
    }

    /** 写入用户选择的场次；传空串表示恢复「按服务端开抢整点」。 */
    public static void setChosenHours(String benefitId, String hours) {
        if (benefitId == null || benefitId.isEmpty()) {
            return;
        }
        String value = hours == null ? "" : hours.trim();
        if (value.isEmpty()) {
            HOURS_STORE.remove(benefitId);
        } else {
            HOURS_STORE.add(benefitId, value);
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