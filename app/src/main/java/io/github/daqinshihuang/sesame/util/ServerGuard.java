package io.github.daqinshihuang.sesame.util;

import org.json.JSONObject;
import org.json.JSONArray;

import android.os.Looper;

import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Date;
import java.util.Deque;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import io.github.daqinshihuang.sesame.data.PerformanceMode;
import io.github.daqinshihuang.sesame.data.RuntimeInfo;
import io.github.daqinshihuang.sesame.util.idMap.UserIdMap;

/**
 * 服务端限制闸：把「1009 限流/验证、系统繁忙、400000040 不支持 rpc」从逐次重试改成按类别降频。
 *
 * <p>实机证据（2026-12-12）：一次 1009 由 NewRpcBridge 内部重试 3 次、外层 ThrottleRetry 再重试 3 次，
 * 单次限流实际会发出 9 次请求；当天上午因此弹出 311 个验证弹窗、598 次「人气太旺」。
 *
 * <p>处理原则：
 * <ul>
 *   <li>验证类（请进行验证 / 风险 / 访问被拒绝）：全局限停 30 分钟，下一个 RPC 入口直接结束本轮；
 *       验证弹窗留给用户手动完成，冷却期间不再自动过验证。</li>
 *   <li>限流类（人气太旺 / 请稍后再试）：单次只停止重试；5 分钟内累计 3 次即全局限停 10 分钟。</li>
 *   <li>繁忙类（系统繁忙 / 102 / 服务器正在开小差）：按账号与 requestType 冷却 10 分钟，不做内部重试。</li>
 *   <li>不支持 rpc（400000040）：接口级冷却（含调用方细分）最长 60 分钟，不做内部重试。</li>
 * </ul>
 *
 * <p>验证、限流与不支持 RPC 状态写入 runtimeInfo.json，进程重启后仍然有效；
 * 102 只是按账号隔离的短时内存冷却，重启即清除。</p>
 */
public final class ServerGuard {

    private static final String TAG = ServerGuard.class.getSimpleName();

    public enum Kind {
        NONE, THROTTLE, VERIFY, BUSY, UNSUPPORTED, NETWORK
    }

    private static final String KEY_UNTIL = "serverGuard.suspendUntil";
    private static final String KEY_KIND = "serverGuard.suspendKind";
    private static final String KEY_INTERFACES = "serverGuard.interfaceCooldown";
    private static final String KEY_BODIES = "serverGuard.interfaceBody";
    private static final String KEY_STREAK = "serverGuard.interfaceStreak";

    /**
     * 验证类只停命中接口。早先这里是全局限停 30 分钟：会员/保险任意一个活动接口要求验证，
     * 森林收取也跟着停，能量到期没人收；实测 13:03–13:28 整段没收能量。
     */
    private static final long VERIFY_INTERFACE_MS = 10 * 60_000L;
    private static final long THROTTLE_SUSPEND_MS = 3 * 60_000L;
    private static final long THROTTLE_WINDOW_MS = 5 * 60_000L;
    private static final int THROTTLE_WINDOW_HITS = 5;

    /**
     * 接口级冷却统一上限 60 分钟。
     * <p>多号轮转下一天可用的时间本来就少，几百分钟的冷却等于当天不再重试；
     * 「不支持 rpc」原先 12 小时、验证逐级翻倍原先封顶 4 小时、限流翻倍原先封顶 2 小时，
     * 现在一律收敛到 60 分钟。既有的超长冷却在读取时同样截到这个上限。
     */
    private static final long INTERFACE_COOLDOWN_MAX_MS = 30 * 60_000L;

    /** 接口级冷却：命中一次就停这个接口，其他接口照常，避免整轮任务被一个接口拖停 */
    private static final long THROTTLE_COOLDOWN_MS = 2 * 60_000L;
    private static final long THROTTLE_COOLDOWN_MAX_MS = INTERFACE_COOLDOWN_MAX_MS;
    private static final long BUSY_COOLDOWN_MS = 3 * 60_000L;
    private static final long UNSUPPORTED_COOLDOWN_MS = INTERFACE_COOLDOWN_MAX_MS;
    /**
     * 请求里没有 source 时（无法按「接口 + 调用方」细分）的 400000040 冷却。
     * <p>日志里 AntOrchard 的切场景就是这种形态：以前 scope 为 null 时只做分类、不冷却，
     * 同一接口被反复重试（两分钟内二十多次），既浪费请求也在抬高风控概率。
     */
    private static final long UNSUPPORTED_UNSCOPED_COOLDOWN_MS = INTERFACE_COOLDOWN_MAX_MS;
    /** 验证态连续命中逐级翻倍，封顶 120 分钟（验证只能人工过，比其它接口多留一倍余量） */
    private static final long VERIFY_COOLDOWN_MAX_MS = 45 * 60_000L;
    /** error 48 / 当前网络不可用：只停该接口 1 分钟，不参与升级，避免真断网被当成风控 */
    private static final long NETWORK_COOLDOWN_MS = 60_000L;
    private static final int INTERFACE_MAP_LIMIT = 200;
    private static final int STREAK_LIMIT = 200;
    /** 验证限停期间每 5 分钟放行一次真实探测，成功即恢复任务，不必等人 */
    private static final long VERIFY_PROBE_INTERVAL_MS = 2 * 60_000L;
    /** 回放应答的最大长度；超长的列表类应答不缓存，改用同类最小应答 */
    private static final int BODY_MAX_LEN = 4096;
    /** 400000040 冷却键里的「接口与调用方」分隔符；只用于拼接，不参与接口名 */
    private static final String SCOPE_MARK = "#scope#";
    /** 102 按账号隔离，避免一个账号的偶发繁忙连坐全部账号 */
    private static final String USER_MARK = "#uid#";
    /** 仅加入返回给调用方的回放副本，不写入缓存原应答 */
    private static final String REPLAY_FIELD = "serverGuardReplay";

    /**
     * 收取主链路：全局限停期间照样放行。
     * 一个会员/保险/运动接口被判风控，不应该把当天的森林收取整轮停掉。
     * 这些接口自己的 1009/验证冷却仍然生效（blockedResponse 先拦）。
     */
    private static final Set<String> CORE_INTERFACES = new HashSet<>(Arrays.asList(
            "alipay.antforest.forest.h5.queryHomePage",
            "alipay.antforest.forest.h5.queryFriendHomePage",
            // 好友榜实际是 antmember 前缀；写成 antforest 时全局限停期间照样拦下好友榜，
            // 调用方拿到 "{}" 只看到「好友榜查询失败[无响应]」，整天偷不到好友能量。
            "alipay.antmember.forest.h5.queryEnergyRanking",
            "alipay.antforest.forest.h5.fillUserRobFlag",
            // 能量明细分页只做当日入账校准，被限停拦下会让今日统计停在旧值。
            "alipay.antmember.forest.h5.pagingQueryEnergyRecord",
            "alipay.antmember.forest.h5.collectEnergy"));

    /**
     * 一次验证事件的有效窗口：超过这个时间还没换接口也没新证据，就当作上一轮遗留。
     * 与验证类接口冷却同量级，冷却期结束还没有结果说明这次验证已经不了了之。
     */
    private static final long CAPTCHA_EPISODE_TTL_MS = VERIFY_INTERFACE_MS;

    private static final long VERIFY_LOG_GAP_MS = 30 * 60_000L;
    private static final long THROTTLE_LOG_GAP_MS = 10 * 60_000L;
    private static final long BUSY_LOG_GAP_MS = 10 * 60_000L;
    private static final long UNSUPPORTED_LOG_GAP_MS = 12 * 3600_000L;
    private static final long NETWORK_LOG_GAP_MS = 10 * 60_000L;
    private static final long BLOCK_LOG_GAP_MS = 10 * 60_000L;

    /** key -> 上次打印时间；用于同类日志去重 */
    private static final Map<String, Long> LAST_LOG = new ConcurrentHashMap<>();
    /** 最近一次限流时间戳，用于识别「成串限流」 */
    private static final Deque<Long> THROTTLE_HITS = new ArrayDeque<>();

    private static volatile long suspendUntil;
    private static volatile Kind suspendKind = Kind.NONE;
    private static volatile boolean suspendLoaded;
    /** 接口名 -> 冷却截止时间；与全局限停分开持久化 */
    private static final Map<String, Long> INTERFACE_UNTIL = new ConcurrentHashMap<>();
    /** 接口名 -> 连续命中次数；失败一次加一，接口成功应答后清零 */
    private static final Map<String, Integer> INTERFACE_STREAK = new ConcurrentHashMap<>();
    /** 由验证态触发的冷却键；验证通过后只清这些，1009/102/400000040 的冷却保持不动 */
    private static final Set<String> VERIFY_KEYS = ConcurrentHashMap.newKeySet();
    /** 下一次允许探测的时间；只对验证限停生效 */
    private static volatile long verifyProbeAt;
    /** 冷却键 -> 触发冷却的那次应答；冷却期原样回放，调用方按原有失败分支处理，不抛异常 */
    private static final Map<String, String> INTERFACE_BODY = new ConcurrentHashMap<>();
    private static volatile boolean interfaceLoaded;

    /**
     * 自动过验证的当前能力状态：只记录**有证据**的结果，未观察过保持 {@link CaptchaAuto#UNKNOWN}。
     * <p>验证冷却文案据此选择：确认不可用就提示用户去支付宝手动完成，
     * 只知道接口在冷却就只说冷却，不再一律写成「验证弹窗自动处理」。
     */
    private static volatile CaptchaAuto captchaAuto = CaptchaAuto.UNKNOWN;
    /** 最近一次能力判定的证据（写进日志，便于对着实机排查） */
    private static volatile String captchaAutoReason = "";
    /**
     * 当前这次验证事件对应的接口：验证结果只有能关联到它时才写进文案。
     * <p>早先这里只有进程级的一份结果，接口 A 自动验证成功后，同一进程里接口 B 的**首次**验证
     * 也会提示「验证已在支付宝内自动完成」（#54 追加复验离线复现），属于张冠李戴。
     */
    private static volatile String captchaEpisode = "";
    private static volatile long captchaEpisodeAt;

    private ServerGuard() {
    }

    /** 自动过验证的能力状态；{@code UNKNOWN} 表示本次没有观察到任何结果。 */
    public enum CaptchaAuto {
        UNKNOWN, READY, UNAVAILABLE
    }

    /**
     * 记录一次自动过验证的实际结果。
     * <p>由验证钩子在**确有证据**时调用：自动提交成功/失败、后台验证不可用、
     * 拿不到可构造的验证入口、验证页结果非成功等。
     *
     * @param available true=自动验证已成功过；false=当前版本/当前弹窗无法自动完成
     */
    public static void noteCaptchaAuto(boolean available, String reason) {
        if (!hasOpenVerifyEpisode()) {
            // 没有正在进行的验证事件：这条结果属于上一次验证，写进文案会张冠李戴
            return;
        }
        captchaAuto = available ? CaptchaAuto.READY : CaptchaAuto.UNAVAILABLE;
        captchaAutoReason = reason == null ? "" : reason;
    }

    /** 是否有仍然有效、可以承接自动验证结果的验证事件。 */
    private static boolean hasOpenVerifyEpisode() {
        return !captchaEpisode.isEmpty()
                && System.currentTimeMillis() - captchaEpisodeAt <= CAPTCHA_EPISODE_TTL_MS;
    }

    /**
     * 标记一次验证事件：换接口（或上一条已过期）就清掉旧证据，
     * 避免接口 B 的首次验证沿用接口 A 的自动验证结果。
     * <p>包内可见，供回归用例按「A 成功 → B 首次验证」的顺序复现。
     */
    static void beginVerifyEpisode(String method) {
        long now = System.currentTimeMillis();
        boolean sameEpisode = method.equals(captchaEpisode) && hasOpenVerifyEpisode();
        if (!sameEpisode) {
            captchaAuto = CaptchaAuto.UNKNOWN;
            captchaAutoReason = "";
        }
        captchaEpisode = method;
        captchaEpisodeAt = now;
    }

    /** 应答分类：只按错误码和固定文案，不看调用方上下文。 */
    public static Kind classify(JSONObject jo) {
        if (jo == null) {
            return Kind.NONE;
        }
        String code = jo.optString("code", "").trim();
        if (code.isEmpty()) {
            code = jo.optString("errorCode", "").trim();
        }
        if ("400000040".equals(code)) {
            return Kind.UNSUPPORTED;
        }
        // 可预期业务结果先出队：这类应答的文案常带「服务器开小差…请稍后再试」（如保护地节点错位、
        // 农场小队未激活 TEAM_NOT_ACTIVATED），语义是「当前状态做不了」而非限流；不排除的话连发 3 次
        // 就会命中 THROTTLE 成串判定、把整轮任务暂停 10 分钟（实机日志 23:27:34 即由此触发）。
        // 直接复用 MessageUtil 的常态判定，避免两处各维护一份码表、新增码时漏改一边
        if (MessageUtil.isExpectedBusinessResult(jo)) {
            return Kind.NONE;
        }
        // 成功应答里也可能出现「风险测评」「验证码」等字样，只有失败应答才参与风控分类
        boolean failed = !jo.optBoolean("success", false) && !jo.optBoolean("isSuccess", false)
                && !"SUCCESS".equals(jo.optString("memo")) && !"SUCCESS".equals(jo.optString("resultCode"));
        if (!failed) {
            return Kind.NONE;
        }
        String text = jo.toString();
        // 「不支持 rpc 调用」有两种形态：400000040（antiep 家族）和框架的
        // 3D26「不支持 rpc 调用，不可重试」（带空格）。后者同样不可重试，按 UNSUPPORTED 处理。
        if (text.contains("不支持 rpc 调用") || text.contains("不支持rpc调用") || text.contains("不支持RPC调用")) {
            return Kind.UNSUPPORTED;
        }
        if (text.contains("请进行验证") || text.contains("验证后继续") || text.contains("风险")
                || text.contains("访问被拒绝") || text.contains("封禁") || text.contains("被限制")) {
            return Kind.VERIFY;
        }
        String resultCode = jo.optString("resultCode", "").trim();
        if ("102".equals(resultCode) || text.contains("系统繁忙")
                || text.contains("服务器正在开小差") || text.contains("系统出错")) {
            return Kind.BUSY;
        }
        // 48「当前网络不可用」既可能是真断网，也可能是服务端断流；只做 1 分钟短冷却，不算风控
        if (jo.optInt("error", 0) == 48 || text.contains("当前网络不可用")) {
            return Kind.NETWORK;
        }
        if (jo.optInt("error", 0) == 1009 || "1009".equals(code) || "1009".equals(resultCode)
                || text.contains("人气太旺") || text.contains("请稍后再试")
                || text.contains("操作存在异常") || text.contains("近期操作异常")) {
            return Kind.THROTTLE;
        }
        return Kind.NONE;
    }

    public static Kind classify(String response) {
        if (response == null || response.isEmpty()) {
            return Kind.NONE;
        }
        try {
            return classify(new JSONObject(response));
        } catch (Throwable t) {
            return Kind.NONE;
        }
    }

    /** 应答是否属于「少打日志、不要内部重试」的类别。 */
    public static boolean isNoise(JSONObject jo) {
        return classify(jo) != Kind.NONE;
    }

    public static boolean isNoise(String response) {
        return classify(response) != Kind.NONE;
    }

    /**
     * 汇总一次应答：按类别延长限停窗口，并做日志去重。
     * <p>由 RPC 桥在拿到响应后调用，method 是真实接口名。
     */
    public static void onResponse(String method, JSONObject jo) {
        onResponse(method, null, jo);
    }

    /**
     * 带请求参数的重载：400000040 的冷却按「接口 + source + requestType」定位。
     * 同一接口换个调用方往往可用（finishTask 的 ANTFARM_ORCHARD 可用、antorchard 被拒），
     * 所以不能按方法名一刀切。
     */
    public static void onResponse(String method, String requestData, JSONObject jo) {
        Kind kind = classify(jo);
        // 解除封印起既不新增风控限停，也不新增接口冷却；响应分类本身仍供调用方记录日志。
        if (PerformanceMode.isCooldownOff()) {
            return;
        }
        // 把分类结果同步给公共节流器：限流/繁忙等失败翻倍退避，恢复正常即复位
        ThrottleFeedback.onRiskControl(method, kind);
        RoundTelemetry.recordRpc(isSuccess(jo));
        if (kind == Kind.NONE) {
            if (isSuccess(jo)) {
                AdaptiveGovernance.record(AdaptiveGovernance.Feedback.SUCCESS, null);
                // 探测请求成功：验证已解除，立刻恢复任务，不用等人
                if (suspendKind == Kind.VERIFY) {
                    clearVerifySuspend();
                    Log.record("✅验证已解除（接口恢复正常），任务继续");
                    NotificationUtil.updateStatusText("验证已解除，任务继续");
                }
                // 接口恢复：清掉它的冷却与连击，下次再失败从基础时长重新算
                clearInterface(method, requestData);
            }
            return;
        }
        long now = System.currentTimeMillis();
        String name = method == null || method.isEmpty() ? "未知接口" : method;
        String body = jo == null ? null : jo.toString();
        AdaptiveGovernance.record(
                kind == Kind.VERIFY ? AdaptiveGovernance.Feedback.HARD_RISK
                        : kind == Kind.UNSUPPORTED ? AdaptiveGovernance.Feedback.TERMINAL
                        : AdaptiveGovernance.Feedback.SOFT_REJECT,
                null);
        switch (kind) {
            case VERIFY: {
                // 新的验证事件：换接口时先作废旧证据，文案只反映这一次验证
                beginVerifyEpisode(name);
                int level = incStreak(name);
                // 只停这一个接口，不动全局：收能量、好友主页等主链路继续跑
                long cool = escalate(VERIFY_INTERFACE_MS, level, VERIFY_COOLDOWN_MAX_MS);
                coolInterface(name, now + cool, body, Kind.VERIFY);
                VERIFY_KEYS.add(name);
                if (shouldLog("verify:" + name, VERIFY_LOG_GAP_MS)) {
                    String tip = "⛔风控验证：" + name + " 需要二次验证，该接口自动降频 "
                            + (cool / 60_000L) + " 分钟（连续第 " + level
                            + " 次），其他任务与收能量继续；" + verifyFollowUpTip();
                    Log.record(tip);
                    Log.other(tip);
                }
                NotificationUtil.updateStatusText("风控验证：接口级降频，任务继续");
                break;
            }
            case THROTTLE: {
                int level = incStreak(name);
                long cool = escalate(THROTTLE_COOLDOWN_MS, level, THROTTLE_COOLDOWN_MAX_MS);
                coolInterface(name, now + cool, body, Kind.THROTTLE);
                int hits;
                synchronized (THROTTLE_HITS) {
                    THROTTLE_HITS.addLast(now);
                    while (!THROTTLE_HITS.isEmpty() && now - THROTTLE_HITS.peekFirst() > THROTTLE_WINDOW_MS) {
                        THROTTLE_HITS.removeFirst();
                    }
                    hits = THROTTLE_HITS.size();
                }
                if (hits >= THROTTLE_WINDOW_HITS && suspend(now + THROTTLE_SUSPEND_MS, Kind.THROTTLE)) {
                    String tip = "⏳限流成串：" + THROTTLE_WINDOW_MS / 60_000 + " 分钟内 " + hits
                            + " 次（最近一次 " + name + "），已暂停全部任务至 "
                            + time(now + THROTTLE_SUSPEND_MS);
                    Log.record(tip);
                    Log.other(tip);
                }
                if (shouldLog("throttle:" + name, THROTTLE_LOG_GAP_MS)) {
                    Log.record("⏳服务端限流：" + name + "（接口冷却 " + (cool / 60_000L)
                            + " 分钟，连续第 " + level + " 次命中，期间不再请求）");
                }
                break;
            }
            case BUSY: {
                String key = busyKey(name, requestData);
                coolInterface(key, now + BUSY_COOLDOWN_MS, body, Kind.BUSY);
                if (shouldLog("busy:" + key, BUSY_LOG_GAP_MS)) {
                    Log.record("🌧️系统繁忙：" + pretty(key) + "（接口冷却 "
                            + BUSY_COOLDOWN_MS / 60_000 + " 分钟，仅当前账号与调用类型）");
                }
                break;
            }
            case UNSUPPORTED: {
                String scope = unsupportedScope(name, requestData);
                if (scope != null) {
                    coolInterface(scope, now + UNSUPPORTED_COOLDOWN_MS, body, Kind.UNSUPPORTED);
                } else {
                    // 没有 source 就无法细分调用方，退化成接口级冷却（同样按 60 分钟上限）；
                    // 不冷却的话同一接口会在同一轮里被反复重试，日志与请求量都会爆掉。
                    coolInterface(name, now + UNSUPPORTED_UNSCOPED_COOLDOWN_MS, body, Kind.UNSUPPORTED);
                }
                if (shouldLog("unsupported:" + name, UNSUPPORTED_LOG_GAP_MS)) {
                    Log.record("🚫不支持 rpc 调用：" + name
                            + (scope == null
                            ? "（调用方未标识，60 分钟内不再请求）"
                            : "（" + scopeLabel(scope) + " 调用方，60 分钟内不再请求）"));
                }
                break;
            }
            case NETWORK:
                coolInterface(name, now + NETWORK_COOLDOWN_MS, body, Kind.NETWORK);
                if (shouldLog("network:" + name, NETWORK_LOG_GAP_MS)) {
                    Log.record("📴网络不可用（error 48）：" + name + "（该接口停 1 分钟，不影响其它接口）");
                }
                break;
            default:
                break;
        }
    }

    public static void onResponse(String method, String response) {
        if (response == null || response.isEmpty()) {
            return;
        }
        try {
            onResponse(method, new JSONObject(response));
        } catch (Throwable ignored) {
        }
    }

    /** 字符串应答 + 请求参数的重载：桥里拿到的是 toJSONString()，这里负责转成 JSONObject 再分类。 */
    public static void onResponse(String method, String requestData, String response) {
        if (response == null || response.isEmpty()) {
            return;
        }
        try {
            onResponse(method, requestData, new JSONObject(response));
        } catch (Throwable ignored) {
        }
    }

    /**
     * RPC 入口检查：全局限停期间直接结束本轮（由 ModelTask 收尾），避免继续刷接口。
     */
    public static void requireAvailable(String method) {
        if (PerformanceMode.isCooldownOff()) {
            return;
        }
        String name = method == null || method.isEmpty() ? "未知接口" : method;
        // 收取/做任务/领奖主链路不受任何全局限停影响
        if (CORE_INTERFACES.contains(name) || AdaptiveGovernance.isCoreInterface(name)) {
            return;
        }
        if (!isSuspended()) {
            return;
        }
        if (suspendKind == Kind.VERIFY && allowVerifyProbe()) {
            return;
        }
        // 限停的调用方本应是任务线程：任务线程不接这个异常最多死一条线程，
        // 而主线程一旦抛出会直接把宿主进程带走，用户看到的就是「支付宝闪退」。
        // 主线程只记录并放行，避免把限停变成崩溃。
        if (Looper.myLooper() == Looper.getMainLooper()) {
            if (shouldLogRisk("suspendMainThread")) {
                Log.record("⏸限停期间主线程发起 RPC，已放行以避免宿主崩溃：" + name);
            }
            return;
        }
        RoundTelemetry.recordGateDeny("SERVER_PAUSE");
        throw new TaskCancelledException(suspendTip() + "，跳过 " + name);
    }

    /**
     * 接口级冷却判断：命中过 1009/102/400000040/验证的接口，在冷却期内直接跳过，不发网络请求。
     * <p>只停这一个接口，其他接口照常跑，避免一个活动内专用接口把整轮任务拖停。
     */
    public static boolean isInterfaceBlocked(String method) {
        return isInterfaceBlocked(method, null);
    }

    public static boolean isInterfaceBlocked(String method, String requestData) {
        return blockedResponse(method, requestData) != null;
    }

    /**
     * 冷却期内的回放应答：不发网络请求，但返回触发冷却的那次错误应答。
     * <p>桥返回 null 会让调用方的 {@code new JSONObject(...)} 抛 JSONException，
     * 而 1009/102/400000040/验证这四类应答是调用方本来就处理过的，原样回放最安全。
     *
     * @return 冷却中返回应答字符串；未冷却返回 null
     */
    public static String blockedResponse(String method, String requestData) {
        // 已有持久化冷却也必须在解除封印后立即失效，不能只阻止新增冷却。
        if (PerformanceMode.isCooldownOff()) {
            return null;
        }
        // 验证限停期间能被放行的只有探测请求，不能被接口冷却回放挡回去
        if (suspendKind == Kind.VERIFY && System.currentTimeMillis() < suspendUntil) {
            return null;
        }
        String name = normalize(method);
        loadPersistedInterfaces();
        long now = System.currentTimeMillis();
        String key = activeKey(name, requestData, now);
        if (key == null) {
            return null;
        }
        Long until = INTERFACE_UNTIL.get(key);
        if (shouldLog("block:" + key, BLOCK_LOG_GAP_MS)) {
            Log.record("⏸接口冷却：" + pretty(key) + "（还剩 "
                    + ((until - now) / 60_000L + 1) + " 分钟，本次不发请求）");
        }
        String body = INTERFACE_BODY.get(key);
        return replayBody(body == null || body.isEmpty()
                ? defaultBody(classify(INTERFACE_BODY.get(key))) : body);
    }

    /**
     * 验证命中的后续处理说明：只说**本次验证已经知道的事实**。
     * <p>早先这里固定写「验证弹窗自动处理，到期自动重试」，但实机上 CaptchaDialogUtil 无可构造方式、
     * waitPageResult 未成功、rdsCaptchaHandle 返回 6 都出现过——自动处理并没有发生，
     * 用户只看到一行「自动处理」，却不知道要自己去支付宝点一下。
     * <p>证据只消费一次：读过就回到 {@code UNKNOWN}，后续没有新证据的验证只提示冷却。
     * 包内可见，供回归用例直接断言文案。
     */
    static String verifyFollowUpTip() {
        CaptchaAuto state = captchaAuto;
        String reason = captchaAutoReason;
        captchaAuto = CaptchaAuto.UNKNOWN;
        captchaAutoReason = "";
        switch (state) {
            case UNAVAILABLE:
                return "自动过验证当前不可用（" + reason
                        + "），请在支付宝内手动完成验证，完成后自动恢复";
            case READY:
                return "验证已在支付宝内自动完成，到期自动重试";
            default:
                return "该接口到期自动重试";
        }
    }

    /**
     * 该接口当前是否被「非网络类」冷却拦着（验证 / 限流 / 繁忙 / 不支持 rpc）。
     * <p>网络恢复重试前用它判断：这些冷却与断网无关，唤醒网络再发一次照样会被回放拦下，
     * 日志里就会出现「网络已恢复，重试请求」紧跟「接口冷却…本次不发请求」的误导序列。
     */
    public static boolean hasNonNetworkCooldown(String method, String requestData) {
        loadPersistedInterfaces();
        String name = normalize(method);
        long now = System.currentTimeMillis();
        String key = activeKey(name, requestData, now);
        if (key == null) {
            return false;
        }
        return classify(INTERFACE_BODY.get(key)) != Kind.NETWORK;
    }

    /**
     * 是否有验证类接口冷却在生效：通知标题据此显示「风控降速」。
     * <p>只读，不改冷却状态、不再写盘。
     */
    public static boolean hasVerifyCooldown() {
        loadPersistedInterfaces();
        long now = System.currentTimeMillis();
        for (Map.Entry<String, Long> entry : INTERFACE_UNTIL.entrySet()) {
            Long until = entry.getValue();
            if (until != null && until > now
                    && classify(INTERFACE_BODY.get(entry.getKey())) == Kind.VERIFY) {
                return true;
            }
        }
        return false;
    }

    /** 是否有任意接口冷却在生效：通知标题据此显示「接口冷却」。 */
    public static boolean hasInterfaceCooldown() {
        loadPersistedInterfaces();
        long now = System.currentTimeMillis();
        for (Long until : INTERFACE_UNTIL.values()) {
            if (until != null && until > now) {
                return true;
            }
        }
        return false;
    }

    /**
     * 当前仍在冷却的接口快照，供「今日概览」展示。
     * <p>只读：不改冷却状态、不再写盘；按剩余时间升序，最多返回 20 条。
     */
    public static java.util.List<Cooldown> cooldownSnapshot() {
        loadPersistedInterfaces();
        long now = System.currentTimeMillis();
        java.util.List<Cooldown> list = new java.util.ArrayList<>();
        for (Map.Entry<String, Long> entry : INTERFACE_UNTIL.entrySet()) {
            Long until = entry.getValue();
            if (until == null || until <= now) {
                continue;
            }
            // 旧版全局 102 已不再参与拦截，也不在概览里伪装成仍生效的冷却。
            if (!entry.getKey().contains(USER_MARK)
                    && classify(INTERFACE_BODY.get(entry.getKey())) == Kind.BUSY) {
                continue;
            }
            list.add(new Cooldown(pretty(entry.getKey()), until));
        }
        list.sort((a, b) -> Long.compare(a.until, b.until));
        if (list.size() > 20) {
            return new java.util.ArrayList<>(list.subList(0, 20));
        }
        return list;
    }

    /** 一条接口冷却记录：展示名 + 到期时间戳 */
    public static final class Cooldown {
        public final String name;
        public final long until;

        Cooldown(String name, long until) {
            this.name = name;
            this.until = until;
        }
    }

    /**
     * 102 冷却键：接口 + 当前账号 + requestType。
     * 庄园饲料领奖是 NORMAL，抽抽乐领次数是 RPC，两者互不阻塞。
     */
    static String busyKey(String method, String requestData) {
        String uid = UserIdMap.getCurrentUid();
        if (uid == null || uid.trim().isEmpty()) {
            uid = "unknown";
        }
        String requestType = "default";
        try {
            JSONObject first = requestData == null ? null : new JSONArray(requestData).optJSONObject(0);
            if (first != null && !first.optString("requestType", "").trim().isEmpty()) {
                requestType = first.optString("requestType").trim().toUpperCase(Locale.ROOT);
            }
        } catch (Throwable ignored) {
        }
        return method + USER_MARK + uid + SCOPE_MARK + requestType;
    }

    private static String activeKey(String name, String requestData, long now) {
        String busyKey = busyKey(name, requestData);
        Long until = INTERFACE_UNTIL.get(busyKey);
        if (until != null && until > now) {
            return busyKey;
        }
        until = INTERFACE_UNTIL.get(name);
        if (until != null && until > now) {
            // 旧版 102 是不带账号的全局键；升级后不再让它连坐其它账号。
            if (classify(INTERFACE_BODY.get(name)) != Kind.BUSY) {
                return name;
            }
        }
        String scope = unsupportedScope(name, requestData);
        if (scope != null) {
            until = INTERFACE_UNTIL.get(scope);
            if (until != null && until > now) {
                return scope;
            }
        }
        return null;
    }

    /** 没缓存到原应答时的同类最小应答，保证调用方仍走既有的失败分支。 */
    private static String defaultBody(Kind kind) {
        switch (kind) {
            case BUSY:
                return "{\"success\":false,\"resultCode\":\"102\",\"memo\":\"系统繁忙，请稍后再试\"}";
            case UNSUPPORTED:
                return "{\"success\":false,\"code\":\"400000040\",\"desc\":\"不支持rpc调用\"}";
            case NETWORK:
                return "{\"success\":false,\"error\":48,\"errorMessage\":\"当前网络不可用，请稍后重试\"}";
            default:
                return "{\"success\":false,\"error\":1009,\"errorMessage\":\"人气太旺啦，请稍后再试\"}";
        }
    }

    /** 调用方可用此标记识别“本地冷却回放”，不得把它当成一次新的服务端失败。 */
    public static boolean isReplay(JSONObject response) {
        return response != null && response.optBoolean(REPLAY_FIELD, false);
    }

    static String replayBody(String body) {
        try {
            return new JSONObject(body).put(REPLAY_FIELD, true).toString();
        } catch (Throwable t) {
            return body;
        }
    }

    /** 把回放应答解析成对象；解析失败返回 null，不影响回放字符串本身。 */
    public static Object parseBody(String body) {
        try {
            return new JSONObject(body);
        } catch (Throwable t) {
            return null;
        }
    }

    /** 400000040 冷却键：method#scope#source|requestType；参数里没有 source 时返回 null（只记日志，不冷却）。 */
    private static String unsupportedScope(String method, String requestData) {
        if (requestData == null || requestData.isEmpty()) {
            return null;
        }
        try {
            JSONObject first = new JSONArray(requestData).optJSONObject(0);
            if (first == null) {
                return null;
            }
            String source = first.optString("source", "").trim();
            if (source.isEmpty()) {
                return null;
            }
            return method + SCOPE_MARK + source + "|" + first.optString("requestType", "").trim();
        } catch (Throwable t) {
            return null;
        }
    }

    private static String scopeLabel(String scope) {
        int i = scope.indexOf(SCOPE_MARK);
        return i < 0 ? scope : scope.substring(i + SCOPE_MARK.length());
    }

    private static String pretty(String key) {
        String display = key;
        int userAt = key.indexOf(USER_MARK);
        if (userAt >= 0) {
            int uidStart = userAt + USER_MARK.length();
            int scopeAt = key.indexOf(SCOPE_MARK, uidStart);
            String uid = key.substring(uidStart, scopeAt >= 0 ? scopeAt : key.length());
            String label = UserIdMap.getMaskName(uid);
            if (label == null || label.isEmpty()) {
                label = uid.length() > 4 ? "账号" + uid.substring(uid.length() - 4) : uid;
            }
            display = key.substring(0, userAt) + USER_MARK + label
                    + (scopeAt >= 0 ? key.substring(scopeAt) : "");
        }
        return display.replace(USER_MARK, " / ").replace(SCOPE_MARK, " / ");
    }

    /** 设置接口冷却；只延长、不缩短。 */
    private static void coolInterface(String method, long until, String body, Kind kind) {
        String name = normalize(method);
        synchronized (ServerGuard.class) {
            // 按类别封顶：验证 120 分钟，其余 60 分钟；几百分钟的冷却在多号轮转下等于当天不再重试
            long cap = System.currentTimeMillis() + maxCooldownFor(kind);
            if (until > cap) {
                until = cap;
            }
            Long prev = INTERFACE_UNTIL.get(name);
            if (prev != null && prev >= until) {
                return;
            }
            INTERFACE_UNTIL.put(name, until);
            INTERFACE_BODY.put(name, body == null || body.length() > BODY_MAX_LEN
                    ? defaultBody(classify(body)) : body);
            pruneInterfaces();
            persistInterfaces();
        }
    }

    /** 接口冷却上限：验证类留 120 分钟，其余统一 60 分钟。 */
    private static long maxCooldownFor(Kind kind) {
        return kind == Kind.VERIFY ? VERIFY_COOLDOWN_MAX_MS : INTERFACE_COOLDOWN_MAX_MS;
    }

    /** 应答是否成功：三套字段任一声明成功即可。 */
    private static boolean isSuccess(JSONObject jo) {
        if (jo == null) {
            return false;
        }
        return jo.optBoolean("success", false) || jo.optBoolean("isSuccess", false)
                || "SUCCESS".equals(jo.optString("memo")) || "SUCCESS".equals(jo.optString("resultCode"));
    }

    /** 连续命中次数：失败一次加一，用于把冷却时长逐级翻倍；接口成功应答后清零。 */
    private static int incStreak(String key) {
        String name = normalize(key);
        synchronized (ServerGuard.class) {
            Integer prev = INTERFACE_STREAK.get(name);
            int level = prev == null ? 1 : prev + 1;
            INTERFACE_STREAK.put(name, level);
            if (INTERFACE_STREAK.size() > STREAK_LIMIT) {
                pruneStreak();
            }
            persistInterfaces();
            return level;
        }
    }

    /** base 翻倍 level-1 次，封顶 max。 */
    private static long escalate(long base, int level, long max) {
        long value = base;
        for (int i = 1; i < level && value < max; i++) {
            value = value * 2;
        }
        return Math.min(value, max);
    }

    /** 手动清空所有接口级冷却；不动全局风控限停，也不清除任务黑名单。 */
    public static int clearAllInterfaceCooldowns() {
        loadPersistedInterfaces();
        int count;
        synchronized (ServerGuard.class) {
            long now = System.currentTimeMillis();
            count = 0;
            for (Long until : INTERFACE_UNTIL.values()) {
                if (until != null && until > now) {
                    count++;
                }
            }
            INTERFACE_UNTIL.clear();
            INTERFACE_BODY.clear();
            INTERFACE_STREAK.clear();
            VERIFY_KEYS.clear();
            synchronized (LAST_LOG) {
                LAST_LOG.clear();
            }
            persistInterfaces();
        }
        Log.record("🧹已手动清除接口冷却，共 " + count + " 条；全局风控限停保持不变");
        return count;
    }

    /** 网络恢复后解除该接口的短冷却，确保紧接着的重试真正发到宿主，而不是回放 error 48。 */
    public static void clearNetworkCooldown(String method) {
        loadPersistedInterfaces();
        String name = normalize(method);
        synchronized (ServerGuard.class) {
            if (classify(INTERFACE_BODY.get(name)) != Kind.NETWORK) {
                return;
            }
            boolean changed = INTERFACE_UNTIL.remove(name) != null;
            changed = INTERFACE_BODY.remove(name) != null || changed;
            changed = INTERFACE_STREAK.remove(name) != null || changed;
            if (changed) {
                persistInterfaces();
            }
        }
    }

    /** 接口恢复：清掉当前账号/调用类型的 102，以及该接口其它冷却与连击计数。 */
    private static void clearInterface(String method, String requestData) {
        String name = normalize(method);
        synchronized (ServerGuard.class) {
            String accountBusyKey = busyKey(name, requestData);
            boolean changed = INTERFACE_UNTIL.remove(accountBusyKey) != null;
            changed = INTERFACE_BODY.remove(accountBusyKey) != null || changed;
            changed = INTERFACE_STREAK.remove(accountBusyKey) != null || changed;
            changed = INTERFACE_UNTIL.remove(name) != null || changed;
            changed = INTERFACE_BODY.remove(name) != null || changed;
            changed = INTERFACE_STREAK.remove(name) != null || changed;
            for (Iterator<Map.Entry<String, Long>> it = INTERFACE_UNTIL.entrySet().iterator(); it.hasNext(); ) {
                Map.Entry<String, Long> entry = it.next();
                if (entry.getKey().startsWith(name + SCOPE_MARK)) {
                    INTERFACE_BODY.remove(entry.getKey());
                    INTERFACE_STREAK.remove(entry.getKey());
                    it.remove();
                    changed = true;
                }
            }
            if (changed) {
                persistInterfaces();
            }
        }
    }

    private static void pruneStreak() {
        long now = System.currentTimeMillis();
        for (Iterator<Map.Entry<String, Integer>> it = INTERFACE_STREAK.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<String, Integer> entry = it.next();
            Long until = INTERFACE_UNTIL.get(entry.getKey());
            if (until == null || until <= now) {
                it.remove();
            }
        }
    }

    private static void pruneInterfaces() {
        if (INTERFACE_UNTIL.size() <= INTERFACE_MAP_LIMIT) {
            return;
        }
        long now = System.currentTimeMillis();
        for (Iterator<Map.Entry<String, Long>> it = INTERFACE_UNTIL.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<String, Long> entry = it.next();
            if (entry.getValue() <= now) {
                INTERFACE_BODY.remove(entry.getKey());
                it.remove();
            }
        }
    }

    private static void loadPersistedInterfaces() {
        if (interfaceLoaded) {
            return;
        }
        synchronized (ServerGuard.class) {
            if (interfaceLoaded) {
                return;
            }
            interfaceLoaded = true;
            try {
                String raw = RuntimeInfo.getInstance().getString(KEY_INTERFACES);
                if (raw == null || raw.isEmpty()) {
                    return;
                }
                JSONObject jo = new JSONObject(raw);
                long now = System.currentTimeMillis();
                Iterator<String> it = jo.keys();
                while (it.hasNext()) {
                    String key = it.next();
                    long until = jo.optLong(key, 0L);
                    if (until > now) {
                        INTERFACE_UNTIL.put(key, until);
                    }
                }
                String rawBodies = RuntimeInfo.getInstance().getString(KEY_BODIES);
                if (rawBodies != null && !rawBodies.isEmpty()) {
                    JSONObject bodies = new JSONObject(rawBodies);
                    Iterator<String> bit = bodies.keys();
                    while (bit.hasNext()) {
                        String key = bit.next();
                        if (INTERFACE_UNTIL.containsKey(key)) {
                            String body = bodies.optString(key, "");
                            if (!body.isEmpty()) {
                                INTERFACE_BODY.put(key, body);
                            }
                        }
                    }
                }
                /*
                 * 旧版本可能已经落盘了 12 小时这类超长冷却：读取时按类别截到现行上限
                 * （验证 120 分钟，其余 60 分钟），不必等旧记录自然过期。
                 */
                for (Map.Entry<String, Long> entry : INTERFACE_UNTIL.entrySet()) {
                    long cap = now + maxCooldownFor(classify(INTERFACE_BODY.get(entry.getKey())));
                    if (entry.getValue() != null && entry.getValue() > cap) {
                        entry.setValue(cap);
                    }
                }
                String rawStreak = RuntimeInfo.getInstance().getString(KEY_STREAK);
                if (rawStreak != null && !rawStreak.isEmpty()) {
                    JSONObject streak = new JSONObject(rawStreak);
                    Iterator<String> sit = streak.keys();
                    while (sit.hasNext()) {
                        String key = sit.next();
                        int level = streak.optInt(key, 0);
                        if (level > 0) {
                            INTERFACE_STREAK.put(key, level);
                        }
                    }
                }
            } catch (Throwable t) {
                Log.i(TAG, "读取接口冷却失败: " + t);
            }
        }
    }

    private static void persistInterfaces() {
        try {
            long now = System.currentTimeMillis();
            JSONObject jo = new JSONObject();
            JSONObject bodies = new JSONObject();
            for (Map.Entry<String, Long> entry : INTERFACE_UNTIL.entrySet()) {
                String key = entry.getKey();
                String body = INTERFACE_BODY.get(key);
                // 102 是短时抖动，只留内存；同时不再把旧版全局 102 写回持久化文件。
                if (classify(body) == Kind.BUSY) {
                    continue;
                }
                if (entry.getValue() != null && entry.getValue() > now) {
                    jo.put(key, entry.getValue());
                    if (body != null && !body.isEmpty()) {
                        bodies.put(key, body);
                    }
                }
            }
            RuntimeInfo.getInstance().put(KEY_INTERFACES, jo.toString());
            RuntimeInfo.getInstance().put(KEY_BODIES, bodies.toString());
            JSONObject streak = new JSONObject();
            for (Map.Entry<String, Integer> entry : INTERFACE_STREAK.entrySet()) {
                if (entry.getValue() != null && entry.getValue() > 0) {
                    streak.put(entry.getKey(), entry.getValue());
                }
            }
            RuntimeInfo.getInstance().put(KEY_STREAK, streak.toString());
        } catch (Throwable t) {
            Log.i(TAG, "写入接口冷却失败: " + t);
        }
    }

    private static String normalize(String method) {
        return method == null || method.isEmpty() ? "未知接口" : method;
    }

    public static boolean isSuspended() {
        if (PerformanceMode.isCooldownOff()) {
            return false;
        }
        loadPersisted();
        return System.currentTimeMillis() < suspendUntil;
    }

    /**
     * 验证通过：清掉验证类冷却与全局限停，让任务立刻恢复。
     * <p>自动过滑块（拼图/字段直提）成功后由验证钩子调用；只清验证造成的冷却，
     * 1009 限流、102 繁忙、400000040 的冷却继续保留，避免验证一过就立刻回撞。
     */
    public static void onVerifySolved() {
        loadPersistedInterfaces();
        boolean changed = false;
        synchronized (THROTTLE_HITS) {
            THROTTLE_HITS.clear();
        }
        synchronized (ServerGuard.class) {
            for (String key : VERIFY_KEYS.toArray(new String[0])) {
                changed = INTERFACE_UNTIL.remove(key) != null || changed;
                INTERFACE_BODY.remove(key);
                INTERFACE_STREAK.remove(key);
            }
            VERIFY_KEYS.clear();
            verifyProbeAt = 0L;
        }
        clearVerifySuspend();
        if (changed) {
            persistInterfaces();
        }
        Log.record("✅验证已通过：解除验证冷却，任务继续");
        NotificationUtil.updateStatusText("验证已通过，任务继续");
    }

    /** 只解除验证限停，不动接口冷却与连击；验证通过或探测成功时调用。 */
    private static void clearVerifySuspend() {
        synchronized (ServerGuard.class) {
            if (suspendKind != Kind.VERIFY) {
                return;
            }
            suspendUntil = 0L;
            suspendKind = Kind.NONE;
            verifyProbeAt = 0L;
            persist(0L, Kind.NONE);
        }
    }

    /** 验证限停期间每 5 分钟放行一次探测；放行的请求会绕过接口冷却。 */
    private static boolean allowVerifyProbe() {
        long now = System.currentTimeMillis();
        synchronized (ServerGuard.class) {
            if (now < verifyProbeAt) {
                return false;
            }
            verifyProbeAt = now + VERIFY_PROBE_INTERVAL_MS;
            Log.record("🔎验证限停中：放行一次探测请求，成功即恢复任务");
            return true;
        }
    }

    public static Kind suspendKind() {
        loadPersisted();
        return suspendKind;
    }

    /** 限停到期时间戳；未限停时可能已过期，展示前先用 {@link #isSuspended()} 判断 */
    public static long suspendUntil() {
        loadPersisted();
        return suspendUntil;
    }

    public static String suspendTip() {
        loadPersisted();
        long now = System.currentTimeMillis();
        if (now >= suspendUntil) {
            // 未限停时不能说「已暂停至 08:00」：这里只表示本次请求不再重试
            return "本次请求未重试";
        }
        long left = suspendUntil - now;
        String what = suspendKind == Kind.VERIFY ? "服务端要求验证" : "服务端限流";
        return what + "，已暂停至 " + time(suspendUntil) + "（剩 " + (left / 60_000L + 1) + " 分钟）";
    }

    /** 风控提示去重：同一模块 30 分钟内只提示一次。 */
    public static boolean shouldLogRisk(String module) {
        return shouldLog("risk:" + (module == null ? "" : module), VERIFY_LOG_GAP_MS);
    }

    /** 账号级「访问被拒绝」的默认限停时长：这类拦截只能等风控冷却或换干净网络，继续请求只会加重风险 */
    private static final long ACCOUNT_RESTRICT_SUSPEND_MS = 30 * 60_000L;

    /**
     * 账号级拒绝访问：「访问被拒绝」「设备可能存在风险」。
     * <p>与滑块/拼图验证不同，这类提示是服务端直接拒绝，手动验证与自动验证都没有可通过的路径；
     * 原先只靠接口级冷却，任务还会继续请求两分钟以上，这里改为全局限停一段时间。
     * <p>按 {@link Kind#VERIFY} 记录：每 5 分钟放行一次探测，接口恢复后自动解除；
     * 进程重启会清掉该状态，下次再遇到会重新判停。
     */
    public static void suspendForAccountRestriction(String tip) {
        if (PerformanceMode.isRiskControlOff()) {
            return;
        }
        long until = System.currentTimeMillis() + ACCOUNT_RESTRICT_SUSPEND_MS;
        if (!suspend(until, Kind.VERIFY)) {
            // 已有更长的限停（或本次判定不更晚）就不重复提示
            return;
        }
        if (shouldLogRisk("accountRestrict")) {
            String text = "⛔账号级限制：支付宝提示[" + (tip == null || tip.isEmpty() ? "访问被拒绝" : tip)
                    + "]，已暂停全部任务至 " + time(until)
                    + "；请关闭代理/VPN 或切换网络后重试";
            Log.record(text);
            Log.other(text);
        }
        NotificationUtil.updateStatusText("支付宝拒绝访问，任务暂停至 " + time(until));
    }

    /** 设置限停窗口；只延长、不缩短。返回是否真的延长了。 */
    private static boolean suspend(long until, Kind kind) {
        synchronized (ServerGuard.class) {
            if (until <= suspendUntil) {
                return false;
            }
            suspendUntil = until;
            suspendKind = kind;
            persist(until, kind);
            return true;
        }
    }

    private static void loadPersisted() {
        if (suspendLoaded) {
            return;
        }
        synchronized (ServerGuard.class) {
            if (suspendLoaded) {
                return;
            }
            suspendLoaded = true;
            try {
                RuntimeInfo info = RuntimeInfo.getInstance();
                long until = info.getLong(KEY_UNTIL, 0L);
                Kind persisted = parseKind(info.getString(KEY_KIND));
                // 旧版本把验证写成全局限停；现在验证只做接口级冷却，读到就丢弃，避免升级后继续停全局
                if (until > System.currentTimeMillis() && persisted != Kind.VERIFY) {
                    suspendUntil = until;
                    suspendKind = persisted;
                }
            } catch (Throwable t) {
                Log.i(TAG, "读取限停状态失败: " + t);
            }
        }
    }

    private static void persist(long until, Kind kind) {
        try {
            RuntimeInfo info = RuntimeInfo.getInstance();
            info.put(KEY_UNTIL, until);
            info.put(KEY_KIND, kind.name());
            info.save();
        } catch (Throwable t) {
            Log.i(TAG, "写入限停状态失败: " + t);
        }
    }

    private static Kind parseKind(String name) {
        if (name == null || name.isEmpty()) {
            return Kind.THROTTLE;
        }
        try {
            return Kind.valueOf(name);
        } catch (Throwable t) {
            return Kind.THROTTLE;
        }
    }

    private static long logGap(Kind kind) {
        switch (kind) {
            case VERIFY:
                return VERIFY_LOG_GAP_MS;
            case THROTTLE:
                return THROTTLE_LOG_GAP_MS;
            case BUSY:
                return BUSY_LOG_GAP_MS;
            case UNSUPPORTED:
                return UNSUPPORTED_LOG_GAP_MS;
            case NETWORK:
                return NETWORK_LOG_GAP_MS;
            default:
                return 60_000L;
        }
    }

    private static boolean shouldLog(String key, long gapMs) {
        long now = System.currentTimeMillis();
        synchronized (LAST_LOG) {
            Long last = LAST_LOG.get(key);
            if (last != null && now - last < gapMs) {
                return false;
            }
            LAST_LOG.put(key, now);
            return true;
        }
    }

    private static String time(long at) {
        try {
            return new SimpleDateFormat("HH:mm", Locale.ROOT).format(new Date(at));
        } catch (Throwable t) {
            return "";
        }
    }
}

