package io.github.daqinshihuang.sesame.model.base;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import io.github.daqinshihuang.sesame.model.normal.base.BaseModel;
import io.github.daqinshihuang.sesame.util.Log;
import io.github.daqinshihuang.sesame.util.TimeUtil;

public class TaskCommon {

    public static volatile Boolean IS_ENERGY_TIME = false;

    public static volatile Boolean IS_AFTER_6AM = false;

    public static volatile Boolean IS_AFTER_8AM = false;

    /** 蚂蚁森林账号受限提示文案（"您暂时无法使用蚂蚁森林，请X天后再试…"）。 */
    public static final String FOREST_RESTRICT_NOTICE = "暂时无法使用蚂蚁森林";

    /** 本轮是否检测到蚂蚁森林封禁；收能量、蹲点收取、好友浇水、返水需按轮次跳过。 */
    private static volatile boolean forestRestricted = false;

    /** 本轮封禁原文，用于拼接醒目提示与跳过日志。 */
    private static volatile String forestRestrictTip = "";

    /** 本轮已输出过跳过日志的行为，避免重复刷屏。 */
    private static final Set<String> forestRestrictSkipLogged = ConcurrentHashMap.newKeySet();

    private static final Pattern FOREST_RESTRICT_DAYS = Pattern.compile("请\\s*(\\d+)\\s*天后再试");
    private static final Pattern FOREST_RESTRICT_UNBAN = Pattern.compile("(\\d{4}-\\d{2}-\\d{2})前后解封");

    /** 一轮任务开始前重置封禁状态，保证“本轮”语义。 */
    public static synchronized void resetForestRestrict() {
        forestRestricted = false;
        forestRestrictTip = "";
        forestRestrictSkipLogged.clear();
    }

    public static boolean isForestRestricted() {
        return forestRestricted;
    }

    /**
     * 任意森林结果/日志命中封禁文案时调用；本轮只识别一次，并输出一条醒目的森林记录。
     */
    public static synchronized void checkForestRestrict(String resultDesc) {
        if (resultDesc == null || !resultDesc.contains(FOREST_RESTRICT_NOTICE) || forestRestricted) {
            return;
        }
        forestRestricted = true;
        forestRestrictTip = resultDesc;
        StringBuilder msg = new StringBuilder("蚂蚁森林已被封禁🚫");
        Matcher days = FOREST_RESTRICT_DAYS.matcher(resultDesc);
        if (days.find()) {
            msg.append("，还剩约").append(days.group(1)).append("天");
        }
        Matcher unban = FOREST_RESTRICT_UNBAN.matcher(resultDesc);
        if (unban.find()) {
            msg.append("，预计").append(unban.group(1)).append("前后解封");
        }
        msg.append("（服务器提示：").append(resultDesc).append("）");
        msg.append("；按轮次模式：本轮不再收能量、蹲点收取、好友浇水、返水");
        Log.forest(msg.toString());
    }

    /** 各行为在进入时标记并输出一次跳过日志；返回 true 表示本轮应跳过该行为。 */
    public static boolean skipForestActionIfRestricted(String action) {
        if (!isForestRestricted()) {
            return false;
        }
        if (forestRestrictSkipLogged.add(action)) {
            Log.forest(action + "🚫森林已封禁，本轮跳过" + action);
        }
        return true;
    }

    /** 兼容旧调用：只判断是否封禁，不输出跳过日志。 */
    public static boolean markForestRestrictSkip(String module) {
        return isForestRestricted();
    }

    /** 从受限原文中提取“请X天后再试”，生成简洁的跳过日志前缀。 */
    public static String forestRestrictShortTip() {
        int start = forestRestrictTip.indexOf("请");
        int end = forestRestrictTip.indexOf("天后再试");
        if (start >= 0 && end > start) {
            return "检测到受限" + forestRestrictTip.substring(start, end + 4);
        }
        return "检测到受限，请稍后再试";
    }

    public static void update() {
        long currentTimeMillis = System.currentTimeMillis();
        IS_ENERGY_TIME = TimeUtil.checkInTimeRange(currentTimeMillis, BaseModel.getEnergyTime().getValue());
        IS_AFTER_6AM = TimeUtil.isAfterOrCompareTimeStr(currentTimeMillis, "0600");
        IS_AFTER_8AM = TimeUtil.isAfterOrCompareTimeStr(currentTimeMillis, "0800");
    }

}
