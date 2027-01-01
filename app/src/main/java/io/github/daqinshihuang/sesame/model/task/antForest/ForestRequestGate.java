package io.github.daqinshihuang.sesame.model.task.antForest;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

import org.json.JSONArray;
import org.json.JSONObject;

import io.github.daqinshihuang.sesame.model.task.antMember.MemberActionBudget;
import io.github.daqinshihuang.sesame.model.task.antMember.MemberActionPacer;
import io.github.daqinshihuang.sesame.model.task.antMember.MemberLoopGuard;
import io.github.daqinshihuang.sesame.model.task.antMember.MemberRequestGate;
import io.github.daqinshihuang.sesame.model.task.antMember.MemberResultPolicy;
import io.github.daqinshihuang.sesame.util.TimeUtil;

/**
 * 蚂蚁森林（antForest）统一请求闸门。
 *
 * <p>此前森林的节奏完全由调用点自己控制：{@code TimeUtil.sleep(500~8000)} 散落 80 余处、
 * 收能量按好友列表逐个/分批收取、能量雨与打地鼠按次数循环、任务逐条申报与领奖、道具卡连续使用、
 * 大富翁掷骰子、集市/绿色行动打卡、巡护与保护地前进，没有每日分类上限、没有单轮请求预算、
 * 没有同 key 尝试上限，也没有按结果的熔断；命中 1009 之前仍会一轮轮空撞，风控后连
 * {@code queryHomePage} 与好友榜一起被拦。
 *
 * <p>本闸门把整包森林 RPC（{@link AntForestRpcCall} 的每个方法、{@link GreenLifeRpcCall}、
 * {@link EcoLifeRpcCall}、{@link GreenPlantBrowse}、{@link AntForestEnergy} 的批量收取
 * {@code requestObject}）统一纳入：
 * <ul>
 *   <li>每日预算：按接口路径映射到 {@code MemberActionBudget} 的森林分类（{@code forest.*}），
 *       落盘 {@code forest_daily_budget.json}；收取主链路（{@link #CORE_APIS}）不占预算，
 *       避免好友多/轮次密时超限把整天的收能量一起锁死；</li>
 *   <li>节拍：最小间隔 350ms + 250ms 稳定抖动；调用点原有的停留/间隔由 {@link #pause(long)} 补足；</li>
 *   <li>循环守卫：单轮 1000 次请求上限、同 key 尝试上限（收能量/游戏放宽，主页/商城收紧）；</li>
 *   <li>熔断：风控（1009）、连续 3 次失败立即停；102（繁忙）与参数非法/活动结束只跳过当前项，不停整轮
 *       （一项接口繁忙不该把当天的收能量一起带走，见 {@code MemberActionPacer}）；</li>
 *   <li>结果分级：{@link #classify(JSONObject)} 兼容森林的 {@code success/resultCode=100|SUCCESS/memo=SUCCESS}
 *       口径；「已领取/已领完/已收取/今日上限/次数上限/已参与/未中奖/非好友/CONFIG_NOT_EXIST」
 *       等幂等或额度类按收尾处理（映射为 ALREADY_DONE），不熔断整轮——森林一轮里几十个好友、
 *       几十个任务/道具各有自己的次数额度，一个上限不能带走整轮。</li>
 * </ul>
 *
 * <p>用法：每轮入口（{@link AntForestV2#run()}）调 {@link #beginRound()}；RPC 前
 * {@link #allow(String, String)}；RPC 后 {@link #record(String)}；循环里用 {@link #isStopped()} 提前退出。
 */
public final class ForestRequestGate {

    /** 单轮最多请求次数（覆盖好友收能量、能量雨/打地鼠、任务逐条、道具、大富翁、巡护）。 */
    private static final int MAX_ROUND_REQUESTS = 1000;
    /** 最小请求间隔（毫秒）。 */
    private static final long MIN_INTERVAL_MS = 350L;
    /** 抖动幅度（毫秒）：稳定伪随机，避免机械固定节奏。 */
    private static final long JITTER_MS = 250L;
    /** 连续失败熔断阈值。 */
    private static final int MAX_CONSECUTIVE_FAILURES = 3;
    /** 同 key 单轮最多尝试次数（默认值；分类放宽/收紧见 {@link #maxAttemptsFor(String)}）。 */
    private static final int DEFAULT_MAX_ATTEMPTS_PER_KEY = 6;

    /** 全局闸门：单进程单实例，跨轮由 {@link #beginRound()} 重置。 */
    private static final MemberRequestGate GATE = new MemberRequestGate(
            "antForest",
            new MemberActionPacer(MAX_ROUND_REQUESTS, MIN_INTERVAL_MS, JITTER_MS, MAX_CONSECUTIVE_FAILURES),
            new MemberLoopGuard(MAX_ROUND_REQUESTS, 20, DEFAULT_MAX_ATTEMPTS_PER_KEY,
                    MAX_CONSECUTIVE_FAILURES, 3),
            ForestBudget::consume);

    /**
     * 收取主链路接口：每日预算耗尽时仍然放行（节拍与熔断照旧）。
     *
     * <p>实测故障：好友多、轮次密的账号单日 queryFriendHomePage 次数轻松超过「主页与状态」的
     * 320 次上限，一旦超限 {@link #allow} 就把整条收取链路一起拒掉——请求根本没发出、
     * 调用方拿到 "{}" 静默返回，日志只剩「0.6 秒结束、本轮完成」和「能量明细[无响应]」。
     * 预算的目的是压制任务/道具/游戏这类可选步骤的重复空撞，不该把「收自己能量、收好友能量」
     * 这条主链路锁死，因此这几个接口只受节拍、同 key 上限与风控熔断约束。
     */
    private static final Set<String> CORE_APIS = new HashSet<>(Arrays.asList(
            "alipay.antforest.forest.h5.queryHomePage",
            "alipay.antforest.forest.h5.queryFriendHomePage",
            // 好友榜实际走 antmember 前缀（见 AntForestRpcCall#queryEnergyRanking），
            // 写成 antforest 时白名单不命中，整条好友能量仍会被「主页与状态」的 320 次预算拦死。
            "alipay.antmember.forest.h5.queryEnergyRanking",
            "alipay.antforest.forest.h5.fillUserRobFlag",
            // 能量明细分页（pagingQueryEnergyRecord）只做当日入账校准：被预算拦下会让今日统计
            // 整天停在旧值，与「收能量」主链路同属不该被预算锁死的一类。
            "alipay.antmember.forest.h5.pagingQueryEnergyRecord",
            "alipay.antmember.forest.h5.collectEnergy"));

    private ForestRequestGate() {
    }

    /** 每轮开头调用：重置节拍与守卫，并校验业务日预算。 */
    public static void beginRound() {
        GATE.beginRound();
        ForestBudget.roll();
    }

    /** 当前是否已熔断（风控 / 上限 / 连续失败 / 单轮预算耗尽）。 */
    public static boolean isStopped() {
        return GATE.isStopped();
    }

    /**
     * 请求前门控：未熔断 + 同 key 本轮尝试未超上限 + 对应分类每日预算未超限。
     * <p>{@link #CORE_APIS}（收自己/好友能量的首页、好友榜、收取）不吃每日预算，只受节拍与熔断约束。
     *
     * @param key      RPC 路径 + 关键参数（如 userId / taskId / propId / gameId）
     * @param category {@code MemberActionBudget.CAT_FOREST_*} 分类
     */
    public static boolean allow(String key, String category) {
        if (GATE.isStopped()) {
            io.github.daqinshihuang.sesame.util.GovernanceDiagnostics.record(
                    "森林", category, io.github.daqinshihuang.sesame.util.GovernancePolicy.Reason.CIRCUIT_BREAK);
            return false;
        }
        if (!GATE.tryRequest(key, maxAttemptsFor(category))) {
            io.github.daqinshihuang.sesame.util.GovernanceDiagnostics.record(
                    "森林", category, io.github.daqinshihuang.sesame.util.GovernancePolicy.Reason.KEY_ATTEMPTS);
            return false;
        }
        if (isCoreApi(key)) {
            // 收取主链路不吃每日预算：否则一次超限就让整天收不到能量（见 CORE_APIS 注释）
            return true;
        }
        return GATE.consumeBudget(category);
    }

    /** key 形如 {@code 接口路径|关键参数}，取接口路径判断是否属于收取主链路。 */
    private static boolean isCoreApi(String key) {
        if (key == null) {
            return false;
        }
        int bar = key.indexOf('|');
        String api = (bar < 0 ? key : key.substring(0, bar)).trim();
        return CORE_APIS.contains(api);
    }

    /**
     * 同 key 单轮尝试上限：收能量（同一好友多个气泡/批量重试）与游戏（按次数循环、广告答题）
     * 放宽；大富翁/任务/道具/合种/巡护中等；主页/商城收紧。
     */
    static int maxAttemptsFor(String category) {
        if (MemberActionBudget.CAT_FOREST_COLLECT.equals(category)) {
            return 240;
        }
        if (MemberActionBudget.CAT_FOREST_GAME.equals(category)) {
            return 120;
        }
        if (MemberActionBudget.CAT_FOREST_TASK.equals(category)) {
            return 80;
        }
        if (MemberActionBudget.CAT_FOREST_MONOPOLY.equals(category)) {
            return 80;
        }
        if (MemberActionBudget.CAT_FOREST_PROP.equals(category)) {
            return 60;
        }
        if (MemberActionBudget.CAT_FOREST_TEAM.equals(category)) {
            return 60;
        }
        if (MemberActionBudget.CAT_FOREST_PATROL.equals(category)) {
            return 60;
        }
        if (MemberActionBudget.CAT_FOREST_HOME.equals(category)) {
            return 40;
        }
        if (MemberActionBudget.CAT_FOREST_MALL.equals(category)) {
            return 40;
        }
        return DEFAULT_MAX_ATTEMPTS_PER_KEY;
    }

    /** 登记一次响应文本：解析后按 {@link #classify(JSONObject)} 分级；空响应按可重试。 */
    public static void record(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            GATE.record(MemberResultPolicy.Outcome.RETRYABLE);
            return;
        }
        try {
            GATE.record(classify(new JSONObject(raw)));
        } catch (Throwable t) {
            GATE.record(MemberResultPolicy.Outcome.UNKNOWN);
        }
    }

    /** 直接登记一次已解析响应（供子流程已持有 JSONObject 的调用点复用）。 */
    public static void record(JSONObject jo) {
        GATE.record(classify(jo));
    }

    /** 直接按通用结果分级登记。 */
    public static void record(MemberResultPolicy.Outcome outcome) {
        GATE.record(outcome);
    }

    /** 登记一次请求异常（网络 / 超时 / 解析失败等）：按可重试登记，连续异常同样熔断。 */
    public static void recordFailure() {
        GATE.record(MemberResultPolicy.Outcome.RETRYABLE);
    }

    /**
     * 森林响应分级：风控 > 不支持 RPC > 终态 > 繁忙 > 成功 > 幂等/额度 > 可重试 > 未知。
     *
     * <p>顺序要点：
     * <ul>
     *   <li>风控最优先，即使同时带 success 也不放过；</li>
     *   <li>成功先于幂等判定：{@code success=true} / {@code isSuccess=true} /
     *       {@code resultCode=100|SUCCESS} / {@code code=100000000} / {@code errCode=0} /
     *       {@code memo=SUCCESS} 都算成功；</li>
     *   <li>「已领取/已领完/已收取/今日上限/次数上限/非好友/CONFIG_NOT_EXIST」等归 ALREADY_DONE
     *       而非 QUOTA_LIMIT：一个任务/好友/道具的上限不应让整轮其他步骤全部停掉；</li>
     *   <li>森林批量收取与好友页面常同时返回多个子结果，凭文本里出现的提示判定；</li>
     *   <li>广告位/道具/好友类接口带 602（当日上限）、H54 等同样按幂等收尾。</li>
     * </ul>
     */
    static MemberResultPolicy.Outcome classify(JSONObject jo) {
        if (jo == null) {
            return MemberResultPolicy.Outcome.UNKNOWN;
        }
        // ServerGuard 本地冷却回放：没有真正打到服务端，不得当成一次新的失败去累计熔断
        if (jo.optBoolean("serverGuardReplay", false)) {
            return MemberResultPolicy.Outcome.ALREADY_DONE;
        }
        String all = textOf(jo).toUpperCase(Locale.ROOT);
        if (all.contains("1009") || all.contains("风控") || all.contains("人气太旺")
                || all.contains("验证后继续") || all.contains("安全验证") || all.contains("风险操作")
                || all.contains("操作频繁") || all.contains("操作过于频繁")
                || all.contains("账号异常") || all.contains("CAPTCHA")
                || all.contains("CHEATING TRAFFIC") || all.contains("封禁") || all.contains("访问受限")) {
            return MemberResultPolicy.Outcome.RISK_CONTROL;
        }
        if (all.contains("400000040") || all.contains("不支持RPC") || all.contains("不支持rpc")
                || all.contains("XRIVERNOTFOUND") || all.contains("RPC调用")) {
            return MemberResultPolicy.Outcome.UNSUPPORTED;
        }
        if (all.contains("1004") || all.contains("INVALID_PARAM") || all.contains("PARAM_ERROR")
                || all.contains("参数非法") || all.contains("参数错误")
                || all.contains("活动已结束") || all.contains("活动结束")
                || all.contains("未开通") || all.contains("未注册") || all.contains("已下架")
                || all.contains("已失效") || all.contains("ILLEGAL_ACCESS")
                || all.contains("SESSION_EXPIRED") || all.contains("NOT_LOGIN")
                || all.contains("AUTH_FAILED") || all.contains("UNAUTHORIZED")) {
            return MemberResultPolicy.Outcome.TERMINAL;
        }
        if (all.contains("SYSTEM_BUSY") || all.contains("服务器正在开小差")
                || all.contains("服务器开小差") || all.contains("系统繁忙") || all.contains("服务繁忙")
                || all.contains("系统拥挤") || all.contains("开小差") || hasCode(jo, "102")) {
            return MemberResultPolicy.Outcome.SERVER_BUSY;
        }
        if (isSuccessLike(jo, all)) {
            return MemberResultPolicy.Outcome.SUCCESS;
        }
        if (all.contains("ALREADY") || all.contains("DUPLICATE") || all.contains("HAS_RECEIVED")
                || all.contains("RECEIVED") || all.contains("CONFIG_NOT_EXIST")
                || all.contains("NOT_FRIEND") || all.contains("非好友")
                || all.contains("已领取") || all.contains("已领完") || all.contains("已领过")
                || all.contains("已经领取") || all.contains("重复领取") || all.contains("无法重复")
                || all.contains("已完成") || all.contains("已签到") || all.contains("已签过")
                || all.contains("已参与") || all.contains("已兑换") || all.contains("已售罄")
                || all.contains("已抢光") || all.contains("已抢完") || all.contains("今日上限")
                || all.contains("今日已") || all.contains("已达上限") || all.contains("次数上限")
                || all.contains("次数已用完") || all.contains("次数不足") || all.contains("每日上限")
                || all.contains("领取上限") || all.contains("超过上限") || all.contains("库存不足")
                || all.contains("未中奖") || all.contains("今日次数")
                || all.contains("H54") || all.contains("602")
                || all.contains("已收取") || all.contains("已收完") || all.contains("已被收取")
                || all.contains("已经被收取") || all.contains("已无能量") || all.contains("无能量")
                || all.contains("已浇水") || all.contains("已浇") || all.contains("浇水次数")
                || all.contains("保护罩") || all.contains("已存在") || all.contains("已过期")
                || all.contains("已结束") || all.contains("已删除") || all.contains("已打卡")
                || all.contains("已浏览") || all.contains("已开通") || all.contains("已满")) {
            return MemberResultPolicy.Outcome.ALREADY_DONE;
        }
        if (all.contains("TIMEOUT") || all.contains("NETWORK") || all.contains("SYSTEM_ERROR")
                || hasCode(jo, "3000") || hasCode(jo, "500") || hasCode(jo, "502")
                || hasCode(jo, "503") || hasCode(jo, "504") || all.contains("网络")
                || all.contains("超时") || all.contains("系统异常") || all.contains("系统出错")
                || all.contains("并发") || all.contains("稍后再试") || all.contains("稍后重试")
                || all.contains("请稍后")) {
            return MemberResultPolicy.Outcome.RETRYABLE;
        }
        return MemberResultPolicy.Outcome.UNKNOWN;
    }

    /** 错误码字段是否精确等于指定数字码（避免 userId 等长数字串里误命中）。 */
    private static boolean hasCode(JSONObject jo, String code) {
        String[] fields = {"resultCode", "code", "errCode", "errorCode"};
        for (String f : fields) {
            if (code.equals(jo.optString(f, "").trim())) {
                return true;
            }
        }
        return false;
    }

    /** 文本形态分级（便于单测）。 */
    static MemberResultPolicy.Outcome classify(String raw) {
        if (raw == null) {
            return MemberResultPolicy.Outcome.UNKNOWN;
        }
        if (raw.trim().isEmpty()) {
            return MemberResultPolicy.Outcome.RETRYABLE;
        }
        try {
            return classify(new JSONObject(raw));
        } catch (Throwable t) {
            return MemberResultPolicy.Outcome.UNKNOWN;
        }
    }

    /** 森林成功口径：success/isSuccess、resultCode=100|SUCCESS、code=100000000、errCode=0、memo=SUCCESS、ret[0] 含 SUCCESS。 */
    private static boolean isSuccessLike(JSONObject jo, String upperText) {
        if (jo.optBoolean("success", false) || jo.optBoolean("isSuccess", false)) {
            return true;
        }
        String resultCode = jo.optString("resultCode", "").trim();
        if ("100".equals(resultCode) || "SUCCESS".equalsIgnoreCase(resultCode)) {
            return true;
        }
        if ("SUCCESS".equalsIgnoreCase(jo.optString("memo", "").trim())) {
            return true;
        }
        if ("100000000".equals(jo.optString("code", "").trim())) {
            return true;
        }
        if ("0".equals(jo.optString("errCode", "").trim())) {
            return true;
        }
        JSONArray ret = jo.optJSONArray("ret");
        if (ret != null && ret.length() > 0
                && ret.optString(0, "").toUpperCase(Locale.ROOT).contains("SUCCESS")) {
            return true;
        }
        return false;
    }

    /** 拼接常见结果字段用于关键词分级。 */
    private static String textOf(JSONObject jo) {
        String[] fields = {"resultCode", "status", "errCode", "code", "errorCode", "error",
                "errorTip", "memo", "desc", "resultDesc", "errorMessage", "errorMsg", "msg",
                "message", "detail", "resultView", "label"};
        StringBuilder sb = new StringBuilder();
        for (String f : fields) {
            String v = jo.optString(f, "");
            if (v != null && !v.isEmpty()) {
                sb.append(v).append(' ');
            }
        }
        JSONArray ret = jo.optJSONArray("ret");
        if (ret != null) {
            for (int i = 0; i < ret.length(); i++) {
                String v = ret.optString(i, "");
                if (v != null && !v.isEmpty()) {
                    sb.append(v).append(' ');
                }
            }
        }
        // 森林批量接口常把每条结果放在列表里（bubbles / friendRanking / taskList 等），
        // 把常见的结果码/文案也拼进来，避免顶层 success=true 把子项失败掩盖。
        JSONArray list = jo.optJSONArray("bubbles");
        if (list != null) {
            for (int i = 0; i < list.length(); i++) {
                JSONObject it = list.optJSONObject(i);
                if (it != null) {
                    sb.append(it.optString("resultCode", "")).append(' ');
                    sb.append(it.optString("resultDesc", "")).append(' ');
                    sb.append(it.optString("memo", "")).append(' ');
                }
            }
        }
        return sb.toString();
    }

    /** 等待到下一次可请求（统一节拍）；已熔断时不等待。 */
    public static void sleep() {
        GATE.sleep();
    }

    /**
     * 兼容原调用点的业务等待（任务停留 / 收取间隔 / 动画等待等）：先走统一节拍，再补足原有更大间隔；
     * 已熔断时立即返回，避免熔断后仍空等长时间。
     */
    public static void pause(long interval) {
        if (GATE.isStopped()) {
            return;
        }
        long start = System.currentTimeMillis();
        GATE.sleep();
        long min = Math.max(interval, MIN_INTERVAL_MS);
        long spent = System.currentTimeMillis() - start;
        if (spent < min) {
            TimeUtil.sleep(min - spent);
        }
    }

    /** 熔断原因（日志用）：节拍器原因 / 循环守卫原因。 */
    public static String stopDetail() {
        return GATE.pacerStopReason() + "/" + GATE.guardStopReason();
    }
}
