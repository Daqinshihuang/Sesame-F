package io.github.daqinshihuang.sesame.util.idMap;

import java.util.Map;

import io.github.daqinshihuang.sesame.util.FileUtil;

public class MemberBenefitIdMap {

    private static final StringMapStore STORE = new StringMapStore(FileUtil::getMemberBenefitIdMapFile);

    public static Map<String, String> getMap() {
        return STORE.getMap();
    }

    public static void add(String key, String value) {
        STORE.add(key, value);
    }

    public static void remove(String key) {
        STORE.remove(key);
    }

    public static void load(String userId) {
        STORE.load(userId);
    }

    public static boolean save(String userId) {
        return STORE.save(userId);
    }

    // ===== Sesame-F 兼容：供移植自 Xu 的会员兑换辅助类调用 =====
    public static String getItemId(String name) {
        return null;
    }

    public static String getRealName(String id) {
        return id;
    }

    public static String getBenefitId(String name) {
        return name;
    }

    public static String searchBenefitByKeyword(String kw) {
        return null;
    }

    public static String getGrabHour(String id) {
        return "";
    }

    public static String getPoint(String id) {
        return "0";
    }

    public static String getStrategyType(String id) {
        return "";
    }

    public static String getYuan(String id) {
        return "0";
    }

    public static void addBenefitDetail(String a, String b, String c, String d,
                                        String e, String f, String g, String h) {
        // M 的 StringMapStore 只保存键值；GR 的扩展详情无对应存储结构，保留空实现兼容。
    }

}