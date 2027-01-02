package io.github.daqinshihuang.sesame.model.task.antMember;

import org.json.JSONObject;

import io.github.daqinshihuang.sesame.data.PerformanceMode;

/**
 * 会员（antMember）RPC 结果分级：把「成功 / 幂等已完成 / 次数上限 / 风控 / 繁忙 / 可重试 /
 * 终态 / 未开通 / 不支持 RPC / 未知」从散落的 {@code MessageUtil.checkSuccess} /
 * {@code checkResultCode} 布尔判断里收敛到一处。
 *
 * <p>现状问题（antMember/ 模块）：
 * <ul>
 *   <li>会员任务链路 35 处 {@code checkSuccess}、76 处 {@code checkResultCode}：失败一律当
 *       普通失败，分不清「今日上限（600000027/28/29/31）」与「临时繁忙（102）」与
 *       「风控（1009 人气太旺 / 验证后继续）」；BaseAntMember 只写了一个
 *       {@code isRiskControl}，仅识别 1009 与「人气太旺」；</li>
 *   <li>会员接口常只回 {@code success:true}（无 desc/resultCode），而通用
 *       {@code checkResultCode} 要求 desc="处理成功"，导致黄金票/福利金/游戏中心各自再写
 *       一套 {@code ok()} 判定，口径漂移；</li>
 *   <li>{@code memberSign()} 对 {@code autoSignInSuccess=false} 也会写入当日标记：
 *       当天未签到成功却不再重试；{@code HAS_RECEIVED}、已领取、已签到等幂等响应被
 *       当成失败重复请求；</li>
 *   <li>{@code AntMember.CheckInTaskRpcManager()} 查询签到状态失败时 {@code claimFailed}
 *       仍为 false，最终写入 {@code AntMember::zmlCheckIn}，整天不再领取；</li>
 *   <li>「已开通/未开通」「400000040 不支持 RPC」「1004 参数非法」等终态失败没有统一归类，
 *       有的每轮重试、有的直接返回吃掉后续任务。</li>
 * </ul>
 *
 * <p>本类只做纯规则判定，不读网络/状态。调用方按 {@link #isSuccessLike(Outcome)} 判成功、
 * 按 {@link #shouldStopLoop(Outcome)} 立即熔断循环、按 {@link #shouldStopDay(Outcome)}
 * 决定是否写当日标记、按 {@link #canRetry(Outcome)} 判断是否可退避重试。
 *
 * <p>注意：会员侧 1009 风控会连任务列表查询一起拦（BaseAntMember 当日失败标记即为此设计），
 * 因此本模块把 {@link Outcome#RISK_CONTROL} 也视为「当日停」（与其它模块仅上限类停当日不同）。
 *
 * <p>纯逻辑类，无 Android / Xposed 依赖。
 *
 * <p>3.9.1 修订：{@link #shouldStopLoop(Outcome)} 只对 {@link Outcome#QUOTA_LIMIT} 与
 * {@link Outcome#RISK_CONTROL} 返回 true；SERVER_BUSY（102）/TERMINAL/UNSUPPORTED 只跳过单项，
 * 不再熔断整轮（此前一项「不支持 rpc」会把庄园抽抽乐、金豆、农场施肥等后续步骤全部停掉）。
 */
public final class MemberResultPolicy {

    private MemberResultPolicy() {
    }

    public enum Outcome {
        /** 明确成功。 */
        SUCCESS,
        /** 幂等已完成（已签到 / 已领取 / HAS_RECEIVED / 已完成）：按成功收尾，不重试。 */
        ALREADY_DONE,
        /** 次数/额度/资源上限（600000027/28/29/31、今日上限、已领完、未中奖）：当日不再试。 */
        QUOTA_LIMIT,
        /** 风控/验证拦截（1009、人气太旺、验证后继续、操作频繁）：立即停止整轮并当日停。 */
        RISK_CONTROL,
        /** 服务端繁忙（102、系统繁忙、开小差）：算一次软失败，计入连续失败达阈值才熔断，不整轮立即停。 */
        SERVER_BUSY,
        /** 瞬时失败（3000、网络、超时、并发等）：可在预算内退避重试。 */
        RETRYABLE,
        /** 终态失败（1004、参数非法、不存在、活动结束、未开通）：不要重复请求。 */
        TERMINAL,
        /** 接口不支持 RPC（400000040 / 不支持rpc / XRiverNotFound）：交给 TaskAlternative。 */
        UNSUPPORTED,
        /** 未知/其他失败：停当前项，不轻易停整轮。 */
        UNKNOWN
    }

    /** 重试基础间隔：2 秒。 */
    public static final long BASE_RETRY_DELAY_MS = 2_000L;
    /** 重试间隔封顶：30 秒。 */
    public static final long MAX_RETRY_DELAY_MS = 30_000L;

    /** 从 JSON 回包提取常见字段后分级。 */
    public static Outcome classify(JSONObject jo) {
        if (jo == null) {
            return Outcome.UNKNOWN;
        }
        String code = codeOf(jo);
        String desc = descOf(jo);
        Outcome byText = classify(code, desc);
        if (byText == Outcome.SUCCESS) {
            return byText;
        }
        // 业务判定优先级：风控/上限/繁忙/幂等/不支持/终态 > success 布尔 > 可重试
        if (byText == Outcome.QUOTA_LIMIT || byText == Outcome.RISK_CONTROL
                || byText == Outcome.SERVER_BUSY || byText == Outcome.ALREADY_DONE
                || byText == Outcome.UNSUPPORTED || byText == Outcome.TERMINAL) {
            return byText;
        }
        if (isOkLike(jo)) {
            return Outcome.SUCCESS;
        }
        if (jo.optBoolean("retryable", false) || jo.optBoolean("retriable", false)) {
            return Outcome.RETRYABLE;
        }
        return byText;
    }

    /**
     * 与会员侧成功判定保持一致：success=true / isSuccess=true，
     * 或 resultCode=100/SUCCESS，或 code=100000000。
     */
    public static boolean isOkLike(JSONObject jo) {
        if (jo == null) {
            return false;
        }
        if (jo.optBoolean("success", false) || jo.optBoolean("isSuccess", false)) {
            return true;
        }
        String resultCode = jo.optString("resultCode", "");
        if ("100".equals(resultCode) || "SUCCESS".equalsIgnoreCase(resultCode)) {
            return true;
        }
        return "100000000".equals(jo.optString("code", ""));
    }

    /** 结果码 + 文案分级。所有入参可空。 */
    public static Outcome classify(String resultCode, String resultDesc) {
        String code = resultCode == null ? "" : resultCode.trim();
        String desc = resultDesc == null ? "" : resultDesc;

        // 风控最优先：命中即停，不能被普通失败文案掩盖
        if ("1009".equals(code) || desc.contains("验证后继续")
                || desc.contains("人气太旺") || desc.contains("风控")
                || desc.contains("风险操作") || desc.contains("操作频繁")
                || desc.contains("操作过于频繁") || desc.contains("安全验证")
                || desc.contains("账号异常")) {
            return Outcome.RISK_CONTROL;
        }
        // 接口不支持 RPC：交给 TaskAlternative，不当作普通失败
        if ("400000040".equals(code) || desc.contains("不支持rpc") || desc.contains("不支持RPC")
                || desc.contains("XRiverNotFound") || desc.contains("rpc调用")) {
            return Outcome.UNSUPPORTED;
        }
        // 未开通 / 参数非法 / 不存在 / 已结束：终态，不重试
        if ("1004".equals(code) || "INVALID_PARAM".equals(code) || "PARAM_ERROR".equals(code)
                || "UNREGISTER".equals(code) || "UNREGISTERED".equals(code)
                || "CLOSED".equals(code) || "OFFLINE".equals(code)
                || "ZM_ACCOUNT_NOT_EXISTED".equals(code)
                || desc.contains("参数非法") || desc.contains("参数错误")
                || desc.contains("未开通") || desc.contains("未注册")
                || desc.contains("已下架") || desc.contains("活动结束")
                || desc.contains("活动已结束") || desc.contains("不存在")) {
            return Outcome.TERMINAL;
        }
        // 次数 / 额度 / 资源上限
        if ("600000027".equals(code) || "600000028".equals(code)
                || "600000029".equals(code) || "600000031".equals(code)
                || "QUOTA_FULL".equals(code) || "LIMIT_EXCEEDED".equals(code)
                || "NO_QUOTA".equals(code) || code.startsWith("B_OVER_LIMIT")
                || desc.startsWith("B_OVER_LIMIT")
                || desc.contains("次数上限") || desc.contains("次数用完") || desc.contains("次数已用完")
                || desc.contains("次数不足") || desc.contains("今日已满") || desc.contains("已达今日")
                || desc.contains("已达上限") || desc.contains("每日上限") || desc.contains("今日上限")
                || desc.contains("已领完") || desc.contains("已抢光") || desc.contains("已抢完")
                || desc.contains("已售罄") || desc.contains("库存不足") || desc.contains("超过上限")
                || desc.contains("已达到上限") || desc.contains("领取上限") || desc.contains("已达最大")
                || desc.contains("未中奖") || desc.contains("今日已领")) {
            return Outcome.QUOTA_LIMIT;
        }
        // 服务端繁忙：临时性，下轮可重试，不应写当日标记
        if ("102".equals(code) || "BUSY".equals(code) || "SYSTEM_BUSY".equals(code)
                || desc.contains("系统繁忙") || desc.contains("服务繁忙")
                || desc.contains("服务器正在开小差") || desc.contains("服务器开小差")
                || desc.contains("系统拥挤") || desc.contains("开小差")) {
            return Outcome.SERVER_BUSY;
        }
        // 幂等已完成：按成功收尾，不再重试
        if ("ALREADY_DONE".equals(code) || "DUPLICATE".equals(code)
                || "HAS_RECEIVED".equals(code) || "RECEIVED".equals(code)
                || "B_HAS_RECEIVED".equals(code)
                || desc.contains("已签到") || desc.contains("已领取") || desc.contains("已经领取")
                || desc.contains("已兑换") || desc.contains("已参与") || desc.contains("已收")
                || desc.contains("无法重复领取") || desc.contains("重复领取")
                || desc.contains("已完成") || desc.contains("无需重复")
                || desc.contains("已签过") || desc.contains("已经签到")) {
            return Outcome.ALREADY_DONE;
        }
        if ("SUCCESS".equalsIgnoreCase(code) || "200".equals(code) || "100".equals(code)
                || "100000000".equals(code)) {
            return Outcome.SUCCESS;
        }
        // 可重试的瞬时失败
        if ("SYSTEM_ERROR".equals(code) || "TIMEOUT".equals(code) || "NETWORK_ERROR".equals(code)
                || "BUSINESS_CONCURRENCE_INTERCEPT".equals(code)
                || "BUSSINESS_CONCURRENCE_INTERCEPT".equals(code)
                || "REMOTE_INVOKE_EXCEPTION".equals(code) || "3000".equals(code)
                || "500".equals(code) || "502".equals(code) || "503".equals(code) || "504".equals(code)
                || desc.contains("网络") || desc.contains("超时") || desc.contains("系统异常")
                || desc.contains("系统出错") || desc.contains("并发") || desc.contains("稍后再试")
                || desc.contains("稍后重试") || desc.contains("请稍后")
                || desc.toLowerCase(java.util.Locale.ROOT).contains("timeout")) {
            return Outcome.RETRYABLE;
        }
        return Outcome.UNKNOWN;
    }

    /** 是否幂等已完成（已签到 / 已领取 / HAS_RECEIVED）。 */
    public static boolean isAlreadyDone(JSONObject jo) {
        return classify(jo) == Outcome.ALREADY_DONE;
    }

    /** 是否风控（供 BaseAntMember 等替换私有 isRiskControl 使用）。 */
    public static boolean isRisk(JSONObject jo) {
        return classify(jo) == Outcome.RISK_CONTROL;
    }

    /** 成功或幂等已完成，均应视为「已收口」。 */
    public static boolean isSuccessLike(Outcome outcome) {
        return outcome == Outcome.SUCCESS || outcome == Outcome.ALREADY_DONE;
    }

    /**
     * 兑换回执的统一成功口径：与会员侧 {@link #isOkLike(JSONObject)} 对齐，
     * 不再要求通用 {@code MessageUtil.checkResultCode} 的 {@code desc="处理成功"} 或 resultCode 200。
     *
     * <p>会员积分兑换接口常见回执是 {@code {"success":true}} 或
     * {@code {"resultCode":"SUCCESS","desc":"..."}}，通用判定会把它们误判为失败；
     * 但风控 / 上限 / 繁忙 / 参数非法 / 不支持 RPC 等明确失败码必须优先排除，
     * 且文案明确写「失败 / 不足 / 未开始」时也不能只凭 success=true 放行。
     */
    public static boolean isExchangeSuccess(JSONObject jo) {
        if (jo == null) {
            return false;
        }
        Outcome outcome = classify(jo);
        if (outcome == Outcome.QUOTA_LIMIT || outcome == Outcome.RISK_CONTROL
                || outcome == Outcome.SERVER_BUSY || outcome == Outcome.TERMINAL
                || outcome == Outcome.UNSUPPORTED) {
            return false;
        }
        // classify 把 isOkLike 的优先级放在普通失败文案之前，因此这里仍要用文案兜底，
        // 防止 {"success":true,"desc":"兑换失败"} / "积分不足" 这类矛盾回执被当成成功；
        // 但服务端明确给了成功码时以码为准，不被文案里的字眼误杀。
        boolean explicitSuccessCode = "100".equals(jo.optString("resultCode", ""))
                || "200".equals(jo.optString("resultCode", ""))
                || "SUCCESS".equalsIgnoreCase(jo.optString("resultCode", ""))
                || "100000000".equals(jo.optString("code", ""));
        if (outcome == Outcome.SUCCESS || outcome == Outcome.ALREADY_DONE) {
            return !hasNestedFailureText(jo) && (explicitSuccessCode || !looksLikeFailureText(descOf(jo)));
        }
        if (isOkLike(jo)) {
            return !hasNestedFailureText(jo) && (explicitSuccessCode || !looksLikeFailureText(descOf(jo)));
        }
        JSONObject data = jo.optJSONObject("data");
        return data != null && isOkLike(data) && !looksLikeFailureText(descOf(data))
                && !hasNestedFailureText(jo);
    }

    /**
     * 顶层之外（data / result 子对象）的失败文案兜底。
     *
     * <p>部分兑换失败回包顶层只给 {@code success:true}，真正原因放在
     * {@code data.desc} / {@code result.desc}（如「兑换失败」「库存不足」）；
     * 旧逻辑只扫顶层 {@link #descOf(JSONObject)}，这类回包会被误判成功，
     * 进而走「回执成功但未核实到账」的错误分支。无论顶层是否给了成功码，
     * 嵌套层明确写失败都按失败处理。
     */
    private static boolean hasNestedFailureText(JSONObject jo) {
        if (jo == null) {
            return false;
        }
        JSONObject data = jo.optJSONObject("data");
        if (data != null && looksLikeFailureText(descOf(data))) {
            return true;
        }
        JSONObject result = jo.optJSONObject("result");
        return result != null && looksLikeFailureText(descOf(result));
    }

    /** 是否服务端明确回执「已兑换 / 已领取」这类幂等完成。 */
    public static boolean isAlreadyExchanged(JSONObject jo) {
        return classify(jo) == Outcome.ALREADY_DONE;
    }

    private static boolean looksLikeFailureText(String desc) {
        if (desc == null || desc.isEmpty()) {
            return false;
        }
        String text = desc.toLowerCase(java.util.Locale.ROOT);
        return text.contains("失败") || text.contains("不足") || text.contains("错误")
                || text.contains("异常") || text.contains("未开抢") || text.contains("未开始")
                || text.contains("未到") || text.contains("抢光") || text.contains("售罄")
                || text.contains("繁忙") || text.contains("拥挤")
                || text.contains("稍后再试") || text.contains("稍后重试");
    }

    /**
     * 命中即应停止本轮该类动作：仅上限（当日已满）与风控。
     *
     * <p>SERVER_BUSY / TERMINAL / UNSUPPORTED 只跳过当前项：前者靠连续失败阈值收敛，
     * 后两者靠 {@code MemberLoopGuard} 的每轮尝试上限兜住，不会死循环。
     */
    public static boolean shouldStopLoop(Outcome outcome) {
        return (outcome == Outcome.QUOTA_LIMIT && !PerformanceMode.isUnlimitedBudget())
                || (outcome == Outcome.RISK_CONTROL && !PerformanceMode.isRiskControlOff());
    }

    /**
     * 是否应写「当日不再尝试」标记：上限类整天停；会员侧 1009 风控会连任务列表查询一起拦，
     * 也整天停（由调用方写模块专属的当日风控标记）。
     */
    public static boolean shouldStopDay(Outcome outcome) {
        return (outcome == Outcome.QUOTA_LIMIT && !PerformanceMode.isUnlimitedBudget())
                || (outcome == Outcome.RISK_CONTROL && !PerformanceMode.isRiskControlOff());
    }

    /** 是否可在预算内退避重试。 */
    public static boolean canRetry(Outcome outcome) {
        return outcome == Outcome.RETRYABLE;
    }

    /** 第 attempt 次失败后的退避毫秒数（指数退避，封顶 {@link #MAX_RETRY_DELAY_MS}）。 */
    public static long retryDelayMs(int attempt) {
        if (PerformanceMode.isCooldownOff()) {
            return 0L;
        }
        int n = Math.max(1, attempt);
        long d = BASE_RETRY_DELAY_MS;
        for (int i = 1; i < n && d < MAX_RETRY_DELAY_MS; i++) {
            d *= 2;
        }
        return Math.min(d, MAX_RETRY_DELAY_MS);
    }

    /** 会员签到：回包是否需要写入「今日已签」标记（autoSignInSuccess=true 才算完成）。 */
    public static boolean isAutoSignDone(JSONObject jo) {
        return jo != null && jo.optBoolean("autoSignInSuccess", false);
    }

    /** 福利金签到：result.todaySignInfo.signApplyDone=true 才算完成。 */
    public static boolean isSignApplyDone(JSONObject jo) {
        if (jo == null) {
            return false;
        }
        JSONObject result = jo.optJSONObject("result");
        JSONObject info = result == null ? null : result.optJSONObject("todaySignInfo");
        return info != null && info.optBoolean("signApplyDone", false);
    }

    /** 提取业务码：依次尝试 resultCode / code / errorCode / error / errorTip。 */
    public static String codeOf(JSONObject jo) {
        if (jo == null) {
            return "";
        }
        return firstNonEmpty(jo.optString("resultCode", ""), jo.optString("code", ""),
                jo.optString("errorCode", ""), jo.optString("error", ""),
                jo.optString("errorTip", ""));
    }

    /**
     * 业务码是否精确等于其中之一。
     * <p>用于替代「拼好的文案里 contains("102"/"500")」这类子串判定：文案里只要出现含该数字的
     * 金额、任务 id、traceId 就会误判成服务繁忙，连续 3 次就把整轮熔断。
     */
    public static boolean codeEquals(JSONObject jo, String... codes) {
        String code = codeOf(jo);
        if (code.isEmpty() || codes == null) {
            return false;
        }
        for (String c : codes) {
            if (c != null && c.equals(code)) {
                return true;
            }
        }
        return false;
    }

    /** 提取业务文案：依次尝试常见描述字段。 */
    public static String descOf(JSONObject jo) {
        if (jo == null) {
            return "";
        }
        return firstNonEmpty(jo.optString("desc", ""), jo.optString("resultDesc", ""),
                jo.optString("errorMessage", ""), jo.optString("memo", ""),
                jo.optString("resultMsg", ""), jo.optString("errorMsg", ""),
                jo.optString("errorTip", ""), jo.optString("resultView", ""));
    }

    private static String firstNonEmpty(String... values) {
        if (values == null) {
            return "";
        }
        for (String v : values) {
            if (v != null && !v.trim().isEmpty()) {
                return v.trim();
            }
        }
        return "";
    }
}
