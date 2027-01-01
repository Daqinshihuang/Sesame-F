package io.github.daqinshihuang.sesame.model.base;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import io.github.daqinshihuang.sesame.model.normal.base.BaseModel;
import io.github.daqinshihuang.sesame.util.Log;
import io.github.daqinshihuang.sesame.util.ModuleStats;
import io.github.daqinshihuang.sesame.util.TimeUtil;
import io.github.daqinshihuang.sesame.util.TodayLedger;

public class TaskCommon {

    public static volatile Boolean IS_ENERGY_TIME = false;

    public static volatile Boolean IS_AFTER_6AM = false;

    public static volatile Boolean IS_AFTER_8AM = false;

    /** 蚂蚁森林账号受限提示文案（"您暂时无法使用蚂蚁森林，请X天后再试…"）。 */
    public static final String FOREST_RESTRICT_NOTICE = "暂时无法使用蚂蚁森林";

    /** 各模块受限文案的公共前缀：森林/庄园/农场/海洋都是"暂时无法使用X"同一模板。 */
    private static final String RESTRICT_PREFIX = "暂时无法使用";

    /** 模块 TAG → 名称关键词：命中"暂时无法使用 + 关键词"即判定该模块本轮受限。 */
    private static final Map<String, String[]> MODULE_RESTRICT_KEYWORDS = new LinkedHashMap<>();

    /** 模块 TAG → 中文名，仅用于日志。 */
    private static final Map<String, String> MODULE_LABELS = new LinkedHashMap<>();

    static {
        MODULE_RESTRICT_KEYWORDS.put("AntFarm", new String[]{"蚂蚁庄园", "庄园"});
        MODULE_RESTRICT_KEYWORDS.put("AntOrchard", new String[]{"芭芭农场", "农场"});
        MODULE_RESTRICT_KEYWORDS.put("AntOcean", new String[]{"神奇海洋", "海洋"});
        MODULE_RESTRICT_KEYWORDS.put("AntStall", new String[]{"蚂蚁新村", "新村"});
        MODULE_RESTRICT_KEYWORDS.put("AntSports", new String[]{"运动"});

        MODULE_LABELS.put("AntFarm", "蚂蚁庄园");
        MODULE_LABELS.put("AntOrchard", "芭芭农场");
        MODULE_LABELS.put("AntOcean", "神奇海洋");
        MODULE_LABELS.put("AntStall", "蚂蚁新村");
        MODULE_LABELS.put("AntSports", "运动");
        // 森林走单独的精确文案检测，但统计口径必须与模块任务名（AntForestV2#getName）一致
        MODULE_LABELS.put("AntForest", "森林");
    }

    /** 本轮是否检测到蚂蚁森林封禁；收能量、蹲点收取、好友浇水、返水需按轮次跳过。 */
    private static volatile boolean forestRestricted = false;

    /** 本轮封禁原文，用于拼接醒目提示与跳过日志。 */
    private static volatile String forestRestrictTip = "";

    /** 本轮已输出过跳过日志的行为，避免重复刷屏。 */
    private static final Set<String> forestRestrictSkipLogged = ConcurrentHashMap.newKeySet();

    /** 本轮其他模块的受限状态：模块 TAG → 受限原文。 */
    private static final Map<String, String> moduleRestrictTips = new ConcurrentHashMap<>();

    /** 其他模块已输出过跳过日志的 "模块|行为"。 */
    private static final Set<String> moduleSkipLogged = ConcurrentHashMap.newKeySet();

    /** 风控(1009)计数：同一模块 10 分钟内命中 5 次即冷却 5 分钟，避免继续撞风控。 */
    private static final long RISK_WINDOW_MS = 10 * 60_000L;
    private static final int RISK_HIT_THRESHOLD = 5;
    private static final long RISK_COOLDOWN_MS = 5 * 60_000L;
    private static final Map<String, Deque<Long>> riskControlHits = new ConcurrentHashMap<>();
    private static final Map<String, Long> riskControlCoolUntil = new ConcurrentHashMap<>();

    private static final Pattern FOREST_RESTRICT_DAYS = Pattern.compile("请\\s*(\\d+)\\s*天后再试");
    private static final Pattern FOREST_RESTRICT_UNBAN = Pattern.compile("(\\d{4}-\\d{2}-\\d{2})前后解封");

    /** 一轮任务开始前重置受限/风控状态，保证“本轮”语义。 */
    public static synchronized void resetRestrictions() {
        forestRestricted = false;
        forestRestrictTip = "";
        forestRestrictSkipLogged.clear();
        moduleRestrictTips.clear();
        moduleSkipLogged.clear();
        riskControlHits.clear();
        riskControlCoolUntil.clear();
    }

    /**
     * 通用受限检测（单一入口）：任意模块的失败文案命中"暂时无法使用 + 模块关键词"时，
     * 标记该模块本轮受限；森林继续走原有的精确文案检测。
     * <p>各模块的失败应答大多经由 {@code MessageUtil.printErrorMessage}，
     * 在那里调用本方法即可覆盖森林、庄园、农场、海洋、新村、运动等全部模块。
     */
    public static synchronized void checkRestrict(String text) {
        if (text == null || text.isEmpty()) {
            return;
        }
        if (text.contains(RESTRICT_PREFIX)) {
            for (Map.Entry<String, String[]> entry : MODULE_RESTRICT_KEYWORDS.entrySet()) {
                for (String keyword : entry.getValue()) {
                    if (text.contains(keyword)) {
                        markModuleRestricted(entry.getKey(), text);
                        return;
                    }
                }
            }
        }
        checkForestRestrict(text);
    }

    private static void markModuleRestricted(String module, String text) {
        if (moduleRestrictTips.putIfAbsent(module, text) != null) {
            return;
        }
        ModuleStats.noteRestricted(statModuleKey(module));
        Log.record(moduleLabel(module) + "已被限制🚫（服务器提示：" + text
                + "）；本轮跳过该模块任务，下一轮重新检测");
    }

    /** 模块 TAG 对应的中文名；未登记的原样返回。 */
    public static String moduleLabel(String module) {
        String label = MODULE_LABELS.get(module);
        return label == null ? module : label;
    }

    /**
     * 统计口径下的模块名：优先用线程绑定的台账模块名，与耗时统计键保持一致；
     * 没有绑定（如 RPC 线程）才退回中文标签，避免同一模块被拆成两条统计。
     */
    private static String statModuleKey(String module) {
        TodayLedger.Entry entry = TodayLedger.current();
        if (entry != null && entry.module != null && !entry.module.isEmpty()) {
            return entry.module;
        }
        return moduleLabel(module);
    }

    /** 该模块本轮是否已受限。 */
    public static boolean isModuleRestricted(String module) {
        return module != null && moduleRestrictTips.containsKey(module);
    }

    /** 进入某行为时标记并输出一次跳过日志；返回 true 表示本轮应跳过该行为。 */
    public static boolean skipModuleActionIfRestricted(String module, String action) {
        if (!isModuleRestricted(module)) {
            return false;
        }
        if (moduleSkipLogged.add(module + "|" + action)) {
            Log.record(moduleLabel(module) + "🚫已受限，本轮跳过" + action);
        }
        return true;
    }

    /** 记录一次风控(1009)命中；同一模块超阈值即进入冷却，避免继续撞风控。 */
    public static void noteRiskControl(String module) {
        if (module == null || module.isEmpty()) {
            return;
        }
        ModuleStats.noteRiskControl(statModuleKey(module));
        // 命中风控即给该模块整体降速：节流键以「模块Tag.」开头，重复命中继续翻倍，5 分钟后自动恢复
        TaskRateLimiter.reportModuleRisk(module, 1000L);
        long now = System.currentTimeMillis();
        Deque<Long> hits = riskControlHits.computeIfAbsent(module, key -> new ArrayDeque<>());
        synchronized (hits) {
            hits.addLast(now);
            while (!hits.isEmpty() && now - hits.peekFirst() > RISK_WINDOW_MS) {
                hits.pollFirst();
            }
            if (hits.size() < RISK_HIT_THRESHOLD) {
                return;
            }
            hits.clear();
            Long previous = riskControlCoolUntil.put(module, now + RISK_COOLDOWN_MS);
            if (previous == null || previous <= now) {
                Log.record(moduleLabel(module) + "连续命中风控(1009)，已冷却"
                        + (RISK_COOLDOWN_MS / 60_000L) + "分钟，期间暂停该模块以降低账号风险");
            }
        }
    }

    /** 该模块是否处于风控冷却期。 */
    public static boolean isModuleRiskCooling(String module) {
        if (module == null) {
            return false;
        }
        Long until = riskControlCoolUntil.get(module);
        if (until == null) {
            return false;
        }
        if (System.currentTimeMillis() >= until) {
            riskControlCoolUntil.remove(module, until);
            return false;
        }
        return true;
    }

    /** 模块本轮是否应整体跳过（已受限或风控冷却中），并输出一次跳过日志。 */
    public static boolean skipModuleIfUnavailable(String module, String action) {
        if (module == null) {
            return false;
        }
        if (isModuleRiskCooling(module)) {
            if (moduleSkipLogged.add(module + "|cool|" + action)) {
                Log.record(moduleLabel(module) + "⏸️风控冷却中，本轮跳过" + action);
            }
            return true;
        }
        return skipModuleActionIfRestricted(module, action);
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
        // 与其它模块的受限分支口径一致：森林受限也要计入 ModuleStats，
        // 否则「本轮汇总」「今日概览」里受限轮数永远是 0。本方法首行已挡重复，同一轮只计一次。
        ModuleStats.noteRestricted(statModuleKey("AntForest"));
        // 记录页只留一句结论：模块名 + 状态图标 + 剩余天数；
        // 服务器原文、跳过范围与重测说明都属于过程信息，不再往记录里堆。
        StringBuilder msg = new StringBuilder("蚂蚁森林⛔已被封禁");
        Matcher days = FOREST_RESTRICT_DAYS.matcher(resultDesc);
        if (days.find()) {
            msg.append("（还剩约").append(days.group(1)).append("天）");
        }
        Log.forest(msg.toString());
    }

    /** 各行为在进入时标记并输出一次跳过日志；返回 true 表示本轮应跳过该行为。 */
    public static boolean skipForestActionIfRestricted(String action) {
        if (!isForestRestricted()) {
            return false;
        }
        if (forestRestrictSkipLogged.add(action)) {
            Log.forest(action + "🚫森林已封禁，本轮跳过" + action + "（其余森林任务照常）");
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
