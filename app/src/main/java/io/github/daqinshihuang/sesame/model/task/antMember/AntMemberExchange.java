/*
 * ===== Sesame-F 能力融合 =====
 * 本文件移植自上游：Xu (Sure-Xu)
 * 原包名：见对应上游仓库（已隔离）
 * 现包名：io.github.daqinshihuang.sesame
 * 说明：保留上游版权与原有能力，仅统一包名、导入与兼容接口。
 */
package io.github.daqinshihuang.sesame.model.task.antMember;

import org.json.JSONArray;
import org.json.JSONObject;

import io.github.daqinshihuang.sesame.data.Model;
import io.github.daqinshihuang.sesame.data.task.ModelTask;
import io.github.daqinshihuang.sesame.hook.ApplicationHook;
import io.github.daqinshihuang.sesame.util.FileUtil;
import io.github.daqinshihuang.sesame.util.Log;
import io.github.daqinshihuang.sesame.util.MessageUtil;
import io.github.daqinshihuang.sesame.util.NotificationUtil;
import io.github.daqinshihuang.sesame.util.Status;
import io.github.daqinshihuang.sesame.util.TaskWakeLock;
import io.github.daqinshihuang.sesame.util.TodayLedger;
import io.github.daqinshihuang.sesame.util.idMap.MemberBenefitIdMap;
import io.github.daqinshihuang.sesame.util.idMap.UserIdMap;
import io.github.daqinshihuang.sesame.ui.settings.WriteResultPolicy;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;

import java.io.File;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;

public class AntMemberExchange {

    private static final String TAG = AntMemberExchange.class.getSimpleName();

    /** 单个秒杀商品每整点最多打几次（初始 + 瞬时重试 + 策略回退，按 15 档 offset 估算留余量）。 */
    private static final int SECKILL_MAX_ATTEMPTS_PER_TARGET = 50;

    /**
     * 普通路径闸门：动态拉库、搜索、详情补全、积分查询与普通兑换共用，注入会员每日预算。
     * <p>静态工具类被任务主轮 / 手动按钮 / 整点预热等多个入口调用，按「每次顶层调用一轮」重置，
     * 跨入口不共享残留的熔断状态。
     */
    private static final MemberRequestGate GATE = new MemberRequestGate("memberExchange",
            new MemberActionPacer(240, 350L, 250L, 12), new MemberLoopGuard(240, 12, 6, 12, 5),
            BaseAntMember::consumeBudget);

    /**
     * 限时抢购定向抓取专用闸门：与兑换/库存刷新隔离，节拍更轻、连续失败阈值更宽。
     * <p>原普通闸门连续 5 次空响应就熔断，一次拉库还没走到「限时抢购补充 / 搜索补充」
     * 就提前收手，是 10/20 点活动商品刷不出来的原因之一。
     */
    private static final MemberRequestGate CRAWL_GATE = new MemberRequestGate("memberExchangeCrawl",
            new MemberActionPacer(600, 80L, 40L, 15), new MemberLoopGuard(600, 20, 8, 15, 8),
            BaseAntMember::consumeBudget);

    /**
     * 库存刷新线程闸门：每轮（约 10 秒一次）刷候选详情，独立于普通路径与秒杀枪，
     * 避免刷新把普通拉库/兑换的轮内计数与熔断带偏。
     */
    private static final MemberRequestGate STOCK_GATE = new MemberRequestGate("memberExchangeStock",
            new MemberActionPacer(40, 400L, 250L, 3), new MemberLoopGuard(40, 4, 4, 3, 3),
            BaseAntMember::consumeBudget);

    /**
     * 整点秒杀枪闸门：毫秒级时序路径专用——节拍间隔/抖动为 0（{@code sleep()} 不等待），
     * 仍受每日预算（exchange.seckill）、单品尝试上限与熔断约束；以整点为轮重置。
     */
    private static final MemberRequestGate SECKILL_GATE = new MemberRequestGate("memberExchangeSecKill",
            new MemberActionPacer(400, 0L, 0L, 6), new MemberLoopGuard(400, 2, SECKILL_MAX_ATTEMPTS_PER_TARGET, 6, 5),
            BaseAntMember::consumeBudget);
    /** 秒杀闸门当前轮对应的「业务日#整点」；换 N 点或跨天才重置，同一整点的 15 档补枪共用一轮。 */
    private static volatile String secKillRoundKey = "";
    private static final Object SEC_KILL_ROUND_LOCK = new Object();

    private static final int LOWER_POINT = 0;
    private static final int UPPER_POINT = 99999999;

    /** 整点前预热提前量：把权益库、候选详情、积分余额都提前备好，到点只发兑换 RPC */
    private static final long SEC_KILL_PREWARM_MS = 15_000L;
    /**
     * 到点后的密集连打：库存是「抢」出来的，不是等出来的。
     * 首次尝试必须踩在整点上，随后按毫秒级补枪，而不是原来 30 秒一枪。
     */
    private static final long[] SEC_KILL_BURST_OFFSETS_MS = {
            0L, 150L, 300L, 500L, 800L, 1_200L, 1_800L, 2_500L, 4_000L, 7_000L
    };
    /** 首枪并发件数：勾选靠前的几件同时发，省掉串行排队的那几百毫秒 */
    private static final int SEC_KILL_FIRST_SHOT_PARALLEL = 5;
    /** 密集连打之后再进入稀疏补抢，直到 5 分钟窗口结束 */
    private static final long[] SEC_KILL_LATE_OFFSETS_MS = {
            30_000L, 60_000L, 120_000L, 180_000L, 300_000L
    };
    private static final long SEC_KILL_RETRY_WINDOW_MS = 300_000L;

    /** 预热产出的秒杀候选（按命中小时缓存在进程内，避免每次尝试重复查详情） */
    private static final List<SecKillCandidate> secKillCandidates =
            new java.util.concurrent.CopyOnWriteArrayList<>();
    /** 当前正在刷新的目标整点；换整点或刷新线程退出后由下一次调度接手 */
    private static volatile long stockRefreshTarget = 0L;
    private static volatile boolean stockRefreshRunning = false;
    private static int secKillCacheHour = -1;
    /** 预热时读到的可用积分；-1 表示未知 */
    private static int secKillPointBalance = -1;
    /** 命中风控的目标小时：本轮不再发请求，避免越撞越死 */
    private static int secKillRiskHour = -1;
    /** 候选为空只提示一次，避免每 200 毫秒刷一行 */
    private static boolean secKillEmptyLogged = false;
    /**
     * 混合支付商品最近一次调起收银台的时间：调起过就不再重复拉页面，
     * 但也不当成「已兑换」，订单是否生成以支付宝兑换记录为准。
     */
    private static final java.util.Map<String, Long> mixedCheckoutOpened = new java.util.concurrent.ConcurrentHashMap<>();
    /** 同一次收银台调起的静默窗口：30 分钟内不再重复拉起 */
    private static final long MIXED_CHECKOUT_REOPEN_MS = 30 * 60_000L;
    /**
     * 本轮已确认「抢不到且重试无意义」的商品（已抢光 / 已下架 / 超出限购）。
     * <p>整点后的十来次补枪如果还去撞这些商品，只会把 RPC 通道和首枪名额浪费掉，
     * 所以命中这类结果后把 benefitId 记下来，本整点剩余尝试直接跳过。
     */
    private static final Set<String> secKillDeadIds =
            java.util.Collections.synchronizedSet(new java.util.HashSet<String>());
    /** 已确认无货商品对应的整点；换整点时清空，避免把上一轮的结论带到下一轮 */
    private static volatile int secKillDeadHour = -1;
    /**
     * 本机时钟与服务端时钟的偏差（服务端 - 本机，毫秒）。
     * <p>抢购是按服务端开抢时刻放库存的，手机时间快/慢 1 秒就整轮打空，所以到点前必须校准。
     */
    private static volatile long serverOffsetMs = 0L;
    /** 校准是否拿到过服务端时间：没拿到时不做偏移，避免拿错字段乱移 */
    private static volatile boolean serverOffsetKnown = false;
    /** 校时结果的采样时刻：超过 TTL 视为过期，整点前重新采样，避免手机被 NTP 校正后仍用旧偏差 */
    private static volatile long serverOffsetSyncedAt = 0L;
    /**
     * 秒杀状态落盘文件：只存「本整点无货商品」与校时结果。
     * <p>宿主在整点前被杀、进程重建后，这两样原本都会丢，导致重复空打已下架商品与「未校时」整轮。
     * <p>单独一个文件，不写进配置文件：配置会随云备份走，也不该被配置同步覆盖。
     */
    private static final String SEC_KILL_STATE_FILE = "member-seckill-state.txt";
    /** 落盘状态是否已尝试读取（每次进程只读一次） */
    private static volatile boolean secKillStateLoaded = false;
    /**
     * 本次兑换是否为「用户在权益页手动点兑换」。
     * <p>手动兑换用独立预算分类：后台任务一轮批量兑换就可能吃掉 {@code exchange.action}
     * 的 20 次额度，用户再点只会被预算挡下，表现为「点了没反应」。
     */
    private static final ThreadLocal<Boolean> MANUAL_ROUND = new ThreadLocal<>();
    /** 最近一次普通请求被门控 / 预算拦下的人话原因（空表示没被拦），用于卡片回写。 */
    /**
     * 最近一次请求被闸门/预算拦下的原因。按线程隔离：手动兑换与整点秒杀并发时，
     * A 商品的拦截原因不会被 B 商品的空回包读走（之前是类级静态字段会串台）。
     */
    private static final ThreadLocal<String> LAST_BLOCK_REASON = ThreadLocal.withInitial(() -> "");

    private static void setBlockReason(String reason) {
        LAST_BLOCK_REASON.set(reason == null ? "" : reason);
    }

    private static String blockReason() {
        String reason = LAST_BLOCK_REASON.get();
        return reason == null ? "" : reason;
    }

    /* ==================== 请求闸门公共封装 ==================== */

    /**
     * 普通请求统一门控：先检查熔断 → 轮内尝试上限 → 每日预算，再发 RPC，解析后按结果分级登记，
     * 最后按节拍等待。被任一门控拒绝返回 {@code null}，调用方按空响应处理。
     *
     * @param category    每日预算分类（{@link MemberActionBudget}）
     * @param key         轮内尝试上限的 key；{@code null} 表示只计轮内总预算不设单品上限
     * @param maxAttempts 本轮该 key 最大尝试次数（key 为 null 时忽略）
     */
    private static String rpc(String category, String key, int maxAttempts, Supplier<String> call) {
        return rpc(category, key, maxAttempts, true, false, call);
    }

    /** 兑换类动作：单品无货 / 下架 / 超限只代表这一件商品，不能熔断整个模块，按动作结果映射登记。 */
    private static String rpcItem(String category, String key, int maxAttempts, Supplier<String> call) {
        return rpc(category, key, maxAttempts, true, true, call);
    }

    /** 时间敏感查询（整点补枪时补查积分等）：仍受预算与熔断约束，但请求后不等待节拍。 */
    private static String rpcUrgent(String category, Supplier<String> call) {
        return rpc(category, null, 0, false, false, call);
    }

    /** 库存刷新线程专用门控：每次刷新是一轮，刷候选详情（exchange.detail）。 */
    private static String stockRpc(String key, int maxAttempts, Supplier<String> call) {
        if (STOCK_GATE.isStopped()
                || !STOCK_GATE.tryRequest(key, maxAttempts)
                || !STOCK_GATE.consumeBudget(MemberActionBudget.CAT_EXCHANGE_DETAIL)) {
            return null;
        }
        String raw = null;
        try {
            raw = call.get();
        } catch (Throwable t) {
            Log.err(TAG, "rpc[" + key + "] err:", t);
            STOCK_GATE.record(MemberResultPolicy.Outcome.RETRYABLE);
            STOCK_GATE.sleep();
            return null;
        }
        STOCK_GATE.record(parse(raw));
        STOCK_GATE.sleep();
        return raw;
    }

    /**
     * 秒杀枪专用门控：不等待节拍（0 间隔），只做熔断检查 / 单品尝试上限 / 每日预算；
     * 发完按单品结果映射登记（无货/下架不熔断整轮，风控立即熔断本整点）。
     */
    private static JSONObject secKillRpc(SecKillCandidate candidate, String strategyType) {
        if (SECKILL_GATE.isStopped()
                || !SECKILL_GATE.tryRequest("shot:" + candidate.benefitId, SECKILL_MAX_ATTEMPTS_PER_TARGET)
                || !SECKILL_GATE.consumeBudget(MemberActionBudget.CAT_EXCHANGE_SECKILL)) {
            return null;
        }
        JSONObject jo = null;
        try {
            jo = parse(AntMemberRpcCall.exchangeMemberBenefit(
                    candidate.benefitId, candidate.itemId, strategyType, candidate.yuan));
        } catch (Throwable t) {
            Log.err(TAG, "secKillExchange err:", t);
        }
        recordItemOutcome(SECKILL_GATE, jo);
        return jo;
    }

    private static String rpc(String category, String key, int maxAttempts,
                              boolean pace, boolean itemAction, Supplier<String> call) {
        setBlockReason("");
        if (GATE.isStopped()) {
            setBlockReason("连续失败已暂停，稍后再试");
            return null;
        }
        if (key == null) {
            if (!GATE.tryRequest()) {
                setBlockReason("本轮请求次数已到上限");
                return null;
            }
        } else if (!GATE.tryRequest(key, maxAttempts)) {
            setBlockReason("这件商品本轮尝试次数已到上限");
            return null;
        }
        if (!GATE.consumeBudget(category)) {
            setBlockReason(MemberActionBudget.label(category) + "已达今日上限");
            return null;
        }
        String raw = null;
        try {
            raw = call.get();
        } catch (Throwable t) {
            Log.err(TAG, "rpc[" + key + "] err:", t);
            GATE.record(MemberResultPolicy.Outcome.RETRYABLE);
            if (pace) {
                GATE.sleep();
            }
            return null;
        }
        JSONObject jo = parse(raw);
        if (itemAction) {
            recordItemOutcome(GATE, jo);
        } else {
            GATE.record(jo);
        }
        if (pace) {
            GATE.sleep();
        }
        return raw;
    }

    /**
     * 限时抢购定向抓取专用门控：只受 CRAWL_GATE 的节拍、轮内上限、熔断与每日预算约束，
     * 不让普通兑换路径的熔断状态把活动商品抓取一起停掉。
     */
    private static String crawlRpc(String category, String key, int maxAttempts, Supplier<String> call) {
        if (CRAWL_GATE.isStopped() || !CRAWL_GATE.tryRequest(key, maxAttempts)
                || !CRAWL_GATE.consumeBudget(category)) {
            return null;
        }
        String raw;
        try {
            raw = call.get();
        } catch (Throwable t) {
            Log.err(TAG, "crawlRpc[" + key + "] err:", t);
            CRAWL_GATE.record(MemberResultPolicy.Outcome.RETRYABLE);
            CRAWL_GATE.sleep();
            return null;
        }
        CRAWL_GATE.record(parse(raw));
        CRAWL_GATE.sleep();
        return raw;
    }

    /**
     * 兑换/秒杀类单品动作的结果登记：无货 / 下架 / 上限按「该商品已结束」处理（不记失败、
     * 不熔断整轮），风控与繁忙照常熔断，瞬时失败计连续失败。
     */
    private static void recordItemOutcome(MemberRequestGate gate, JSONObject jo) {
        if (jo == null) {
            gate.record(MemberResultPolicy.Outcome.RETRYABLE);
            return;
        }
        switch (MemberResultPolicy.classify(jo)) {
            case SUCCESS:
            case ALREADY_DONE:
                gate.record(MemberResultPolicy.Outcome.SUCCESS);
                break;
            case RISK_CONTROL:
                gate.record(MemberResultPolicy.Outcome.RISK_CONTROL);
                break;
            case SERVER_BUSY:
                gate.record(MemberResultPolicy.Outcome.SERVER_BUSY);
                break;
            case QUOTA_LIMIT:
            case TERMINAL:
            case UNSUPPORTED:
                gate.record(MemberResultPolicy.Outcome.ALREADY_DONE);
                break;
            default:
                gate.record(MemberResultPolicy.Outcome.RETRYABLE);
                break;
        }
    }

    /** 解析 RPC 文本；空 / 非 JSON 返回 null（调用方按无回包处理，不能抛到外层中断整轮）。 */
    private static JSONObject parse(String raw) {
        if (raw == null) {
            return null;
        }
        String text = raw.trim();
        if (text.isEmpty()) {
            return null;
        }
        try {
            return new JSONObject(text);
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** 整点秒杀每整点生成一个新轮：同一整点的 15 档补枪与并发首枪共用轮内计数，换点/跨天重置。 */
    private static void beginSecKillRound(int hour) {
        String key = MemberClock.todayKey(System.currentTimeMillis()) + "#" + hour;
        synchronized (SEC_KILL_ROUND_LOCK) {
            if (!key.equals(secKillRoundKey)) {
                secKillRoundKey = key;
                SECKILL_GATE.beginRound();
            }
        }
    }

    /* ==================== 动态全量拉库 ==================== */

    /** 天天兑宝贝专区（硬编码 deliveryId） */
    private static final String[] TTZ_DELIVERY_IDS = {
            "94000SR2025092914966006", "94000SR2025091714812006", "94000SR2025103015307004",
            "94000SR2025120515776001", "94000SR2025120515776002", "94000SR2025120515775004"
    };
    /** 热门商品硬编码 entityId（补全 queryShandieEntityList） */
    private static final String[] HOT_ENTITY_IDS = {
            "202510110476374689", "202411271113950678", "202503282068512481", "202506300100792704",
            "202509221475253538", "202511031493192643", "202504011766076720", "202511280684183793",
            "202504011912099770", "202504011027283348", "202511201305001884", "202511250514181097",
            "202509090310811271", "202510111659672001", "202511250394607737", "202503280143371402",
            "202512151094741302", "202511272065690214", "202511240789338173", "202512011252766616",
            "202402040038601137", "AMS2025010930059205", "AMS2024102534952789", "202412101362244986",
            "202508191632628208", "202508191118960837", "202508190493666634", "202508190199255438",
            "202508191995966892", "202508191969981774", "202510101997752285", "202510100708029984",
            "202510101512061411", "202510240428358329", "202509291033091128", "202407020171144796",
            "202509080777177741", "202510151693220726", "202503170091439407", "202509011173580856"
    };
    /** 详情补全硬编码 benefitId（querySingleBenefitDetail） */
    private static final String[] HOT_BENEFIT_IDS = {
            "202605131525470415", "202603091925734720", "202411271113950678", "202602040346754807",
            "202506300100792704", "202608190575855482", "202605190253221474", "202605140483303782"
    };
    /** 搜索频道补充关键词（searchMemberBenefit） */
    private static final String[] SEARCH_KEYWORDS = {
            "马克杯", "保温杯", "抽纸", "洗衣液", "洗洁精", "沐浴露",
            "洗发水", "数据线", "充电宝", "耳机", "雨伞", "咖啡", "零食", "视频会员"
    };

    /**
     * 动态全量拉取权益库并收录（幂等）。
     * 流程：导航分类 → 各专区/闪蝶 → 积分区间流 → 全积分兜底流 →
     * 天天兑宝贝专区 → 热门商品 → 详情补全 → 搜索频道补充。
     */
    public static void fetchDynamicBenefits() {
        try {
            GATE.beginRound();
            CRAWL_GATE.beginRound();
            String userId = UserIdMap.getCurrentUid();
            Set<String> crawled = new LinkedHashSet<>();
            crawlSeen.clear();

            // 1) 导航分类：逐个爬取专区与闪蝶（deliveryIdList 是数组，非单值）
            String naviStr = rpc(MemberActionBudget.CAT_EXCHANGE_BROWSE, "naviFlow", 4,
                    AntMemberRpcCall::queryNavigationWithFilter);
            if (naviStr == null || naviStr.isEmpty()) {
                // 服务端偶发空响应（夜间/风控），直接跳过本轮，避免 new JSONObject("") 抛解析异常
                return;
            }
            JSONObject naviJo = parse(naviStr);
            if (naviJo == null) {
                return;
            }
            JSONArray naviInfoList = naviJo.optJSONObject("data") != null
                    ? naviJo.getJSONObject("data").optJSONArray("naviInfoList")
                    : naviJo.optJSONArray("naviInfoList");
            if (naviInfoList != null && naviInfoList.length() > 0) {
                for (int i = 0; i < naviInfoList.length(); i++) {
                    if (GATE.isStopped()) {
                        break;
                    }
                    JSONObject navi = naviInfoList.optJSONObject(i);
                    if (navi == null) {
                        continue;
                    }
                    String naviCode = navi.optString("naviCode", "");
                    JSONArray deliveryIdList = navi.optJSONArray("deliveryIdList");
                    JSONArray customFilters = navi.optJSONObject("filterConfig") != null
                            ? navi.optJSONObject("filterConfig").optJSONArray("customFilters") : null;
                    String naviTitle = navi.optString("naviName",
                            navi.optString("name", navi.optString("title", "")));
                    boolean limitedChannel = MemberCrawlPolicy.isLimitedSaleText(naviTitle)
                            || MemberCrawlPolicy.isLimitedSaleText(naviCode);
                    String naviHours = MemberCrawlPolicy.parseHoursFromText(naviTitle);
                    if (limitedChannel) {
                        Log.i(TAG, "发现限时抢购导航[" + naviTitle + "] naviCode=" + naviCode
                                + (naviHours.isEmpty() ? "" : " 场次=" + naviHours));
                    }

                    // 1.1 专区 + 闪蝶
                    if (deliveryIdList != null) {
                        for (int d = 0; d < deliveryIdList.length(); d++) {
                            if (GATE.isStopped()) {
                                break;
                            }
                            final String deliveryId = deliveryIdList.optString(d);
                            if (deliveryId.isEmpty() || !crawled.add(deliveryId)) {
                                continue;
                            }
                            int zoneAdded = 0;
                            try {
                                JSONObject zoneJo = parse(rpc(MemberActionBudget.CAT_EXCHANGE_BROWSE,
                                        "zone:" + deliveryId, 4,
                                        () -> AntMemberRpcCall.queryDeliveryZoneDetail(deliveryId)));
                                if (zoneJo != null) {
                                    JSONArray briefs = zoneJo.optJSONArray("briefConfigInfos");
                                    if (briefs != null) {
                                        int before = MemberBenefitIdMap.getMap().size();
                                        for (int b = 0; b < briefs.length(); b++) {
                                            parseAndAddBenefitObject(briefs.optJSONObject(b));
                                        }
                                        zoneAdded = MemberBenefitIdMap.getMap().size() - before;
                                    }
                                }
                            } catch (Throwable t) {
                                Log.err(TAG, "专区详情 err deliveryId=" + deliveryId, t);
                            }
                            if (GATE.isStopped()) {
                                break;
                            }
                            int shandieAdded = crawlShandieZoneByDeliveryId(deliveryId,
                                    MemberCrawlPolicy.crawlPages("shandie"));
                            Log.i(TAG, "专区 deliveryId=" + deliveryId + " 收录 " + (zoneAdded + shandieAdded) + " 件");
                        }
                    }

                    // 1.1b 导航里的 topIds 活动位：限时抢购商品常挂在顶位而非普通分类流
                    JSONArray topIds = navi.optJSONArray("topIds");
                    if (topIds != null && topIds.length() > 0 && !CRAWL_GATE.isStopped()) {
                        List<String> topIdList = new ArrayList<>();
                        for (int t = 0; t < topIds.length(); t++) {
                            String topId = topIds.optString(t);
                            if (!topId.isEmpty()) {
                                topIdList.add(topId);
                            }
                        }
                        if (!topIdList.isEmpty()) {
                            try {
                                JSONObject jo = parse(crawlRpc(MemberActionBudget.CAT_EXCHANGE_BROWSE,
                                        "topIds:" + naviCode, 4,
                                        () -> AntMemberRpcCall.queryShandieEntityList(
                                                null, null, topIdList, 1, 50)));
                                if (jo != null) {
                                    JSONArray benefits = jo.optJSONArray("benefits");
                                    if (benefits != null) {
                                        for (int b = 0; b < benefits.length(); b++) {
                                            JSONObject item = benefits.optJSONObject(b);
                                            parseAndAddBenefitObject(item);
                                            if (!naviHours.isEmpty() && item != null) {
                                                stampActivityHours(item, naviHours);
                                            }
                                        }
                                    }
                                }
                            } catch (Throwable t) {
                                Log.err(TAG, "导航 topIds 活动位 err naviCode=" + naviCode, t);
                            }
                        }
                    }

                    // 1.2 积分区间流（customFilters）
                    if (customFilters != null) {
                        for (int c = 0; c < customFilters.length(); c++) {
                            if (GATE.isStopped()) {
                                break;
                            }
                            JSONObject filter = customFilters.optJSONObject(c);
                            if (filter == null) {
                                continue;
                            }
                            int pointMin = filter.optInt("pointMin", 0);
                            int pointMax = filter.optInt("pointMax", 0);
                            if (pointMax <= 0) {
                                pointMax = 99999999;
                            }
                            final String naviCodeValue = naviCode;
                            final int minPoint = pointMin;
                            final int maxPoint = pointMax;
                            try {
                                int maxPages = MemberCrawlPolicy.crawlPages("filter");
                                for (int page = 1; page <= maxPages; page++) {
                                    if (GATE.isStopped()) {
                                        break;
                                    }
                                    final int pageNum = page;
                                    JSONObject jo = parse(rpc(MemberActionBudget.CAT_EXCHANGE_BROWSE,
                                            "filter:" + naviCodeValue + ":" + minPoint + ":" + maxPoint
                                                    + ":" + pageNum, 4,
                                            () -> AntMemberRpcCall.queryIndexNaviBenefitFlowV2(
                                                    naviCodeValue, true, minPoint, maxPoint, pageNum, 30)));
                                    if (jo == null) {
                                        break;
                                    }
                                    JSONArray list = jo.optJSONArray("entityInfoList");
                                    if (list != null) {
                                        for (int e = 0; e < list.length(); e++) {
                                            JSONObject entity = list.optJSONObject(e);
                                            if (entity != null) {
                                                parseAndAddBenefitObject(entity);
                                                if (!naviHours.isEmpty()) {
                                                    stampActivityHours(entity, naviHours);
                                                }
                                            }
                                        }
                                    }
                                    if (jo.optInt("nextPageNum", 0) <= pageNum) {
                                        break;
                                    }
                                }
                            } catch (Throwable t) {
                                Log.err(TAG, "积分区间流 err", t);
                            }
                        }
                    }

                    // 1.3 各分类全积分流：翻深到 5 页，限量商品常被推荐排序挤到后面
                    for (int page = 1; page <= MemberCrawlPolicy.crawlPages("flow"); page++) {
                        if (GATE.isStopped()) {
                            break;
                        }
                        try {
                            final String naviCodeValue = naviCode;
                            final int pageNum = page;
                            JSONObject jo = parse(rpc(MemberActionBudget.CAT_EXCHANGE_BROWSE,
                                    "flow:" + naviCodeValue + ":" + pageNum, 6,
                                    () -> AntMemberRpcCall.queryIndexNaviBenefitFlowV2(
                                            naviCodeValue, false, 0, 99999999, pageNum, 30)));
                            if (jo == null) {
                                break;
                            }
                            JSONArray list = jo.optJSONArray("entityInfoList");
                            if (list != null) {
                                for (int e = 0; e < list.length(); e++) {
                                    JSONObject entity = list.optJSONObject(e);
                                    if (entity != null) {
                                        parseAndAddBenefitObject(entity);
                                        if (!naviHours.isEmpty()) {
                                            stampActivityHours(entity, naviHours);
                                        }
                                    }
                                }
                            }
                            int next = jo.optInt("nextPageNum", 0);
                            if (next <= pageNum || next == 0) {
                                break;
                            }
                        } catch (Throwable t) {
                            Log.err(TAG, "分类全积分流 err page=" + page, t);
                        }
                    }
                }
            } else {
                // 1') 兜底流（无导航时，翻页至无下一页，上限 5 页）
                int pageNum = 1;
                while (pageNum > 0 && pageNum <= 5) {
                    if (GATE.isStopped()) {
                        break;
                    }
                    final int p = pageNum;
                    JSONObject jo = parse(rpc(MemberActionBudget.CAT_EXCHANGE_BROWSE,
                            "fallback:" + p, 4,
                            () -> AntMemberRpcCall.queryIndexNaviBenefitFlowV2(p, 30)));
                    if (jo == null || !MessageUtil.checkResultCode(TAG, jo)) {
                        Log.i(TAG, "兜底流 page=" + pageNum + " 失败 "
                                + (jo == null ? "空响应" : jo.optString("desc")));
                        break;
                    }
                    parseAndAddBenefit(jo.toString());
                    int next = jo.optInt("nextPageNum", 0);
                    int adNext = jo.optInt("nextAdPageNum", 0);
                    if (next > pageNum) {
                        pageNum = next;
                    } else if (adNext > pageNum) {
                        pageNum = adNext;
                    } else {
                        break;
                    }
                }
            }

            // 2) 天天兑宝贝专区（硬编码 deliveryId）
            for (String deliveryId : TTZ_DELIVERY_IDS) {
                if (GATE.isStopped()) {
                    break;
                }
                try {
                    int added = crawlShandieZoneByDeliveryId(deliveryId,
                            MemberCrawlPolicy.crawlPages("shandie"));
                    if (added > 0) {
                        Log.i(TAG, "天天兑宝贝专区 " + deliveryId + " 收录 " + added + " 件");
                    }
                } catch (Throwable t) {
                    Log.err(TAG, "天天兑专区 err " + deliveryId, t);
                }
            }

            // 3) 热门商品（硬编码 entityId）
            try {
                if (GATE.isStopped()) {
                    Log.i(TAG, "拉库中途熔断，跳过热门商品与后续补全");
                } else {
                    List<String> entityIds = new ArrayList<>(HOT_ENTITY_IDS.length);
                    Collections.addAll(entityIds, HOT_ENTITY_IDS);
                    JSONObject jo = parse(rpc(MemberActionBudget.CAT_EXCHANGE_BROWSE, "hotEntity", 4,
                            () -> AntMemberRpcCall.queryShandieEntityList(null, entityIds, null, 1, 50)));
                    if (jo != null && jo.optBoolean("success", false)) {
                        JSONArray benefits = jo.optJSONArray("benefits");
                        if (benefits != null) {
                            for (int i = 0; i < benefits.length(); i++) {
                                parseAndAddBenefitObject(benefits.optJSONObject(i));
                            }
                        }
                    }
                }
            } catch (Throwable t) {
                Log.err(TAG, "热门商品 err", t);
            }

            // 4) 详情补全（硬编码 benefitId）
            for (String benefitId : HOT_BENEFIT_IDS) {
                if (GATE.isStopped()) {
                    break;
                }
                try {
                    JSONObject jo = parse(rpc(MemberActionBudget.CAT_EXCHANGE_DETAIL,
                            "detail:" + benefitId, 4,
                            () -> AntMemberRpcCall.querySingleBenefitDetail(benefitId)));
                    if (jo != null && jo.optBoolean("success", false)) {
                        JSONObject detail = jo.optJSONObject("benefitDetail");
                        if (detail != null) {
                            parseAndAddBenefitObject(detail);
                        }
                    }
                } catch (Throwable t) {
                    Log.err(TAG, "详情补全 err " + benefitId, t);
                }
            }

            // 5) 详情补全：仅补 detail 缺失的权益（避免重复请求）
            int patched = 0;
            for (String benefitId : MemberBenefitIdMap.getMap().keySet()) {
                if (GATE.isStopped()) {
                    break;
                }
                if (!MemberBenefitIdMap.getItemId(benefitId).isEmpty()) {
                    continue;
                }
                parseAndAddBenefit(rpc(MemberActionBudget.CAT_EXCHANGE_DETAIL,
                        "detail:" + benefitId, 4,
                        () -> AntMemberRpcCall.querySingleBenefitDetail(benefitId)));
                patched++;
                if (patched > 50) {
                    break;
                }
            }

            // 6) 搜索频道补充（硬编码关键词）
            int searchAdded = 0;
            for (String keyword : SEARCH_KEYWORDS) {
                if (GATE.isStopped()) {
                    break;
                }
                try {
                    JSONObject jo = parse(rpc(MemberActionBudget.CAT_EXCHANGE_SEARCH,
                            "search:" + keyword, 4,
                            () -> AntMemberRpcCall.searchMemberBenefit(keyword, 1, 20)));
                    JSONArray list = jo == null ? null : jo.optJSONArray("entityInfoList");
                    if (list != null) {
                        for (int i = 0; i < list.length(); i++) {
                            JSONObject entity = list.optJSONObject(i);
                            if (entity != null) {
                                JSONObject benefitInfo = entity.optJSONObject("benefitInfo");
                                if (benefitInfo != null) {
                                    int before = MemberBenefitIdMap.getMap().size();
                                    parseAndAddBenefitObject(benefitInfo);
                                    searchAdded += MemberBenefitIdMap.getMap().size() - before;
                                }
                            }
                        }
                    }
                } catch (Throwable t) {
                    Log.err(TAG, "搜索补充 err " + keyword, t);
                }
            }
            if (searchAdded > 0) {
                Log.i(TAG, "搜索频道补充收录 " + searchAdded + " 件");
            }

            // 7) 限时抢购定向搜索：10/20 点活动商品常只在活动频道或搜索里出现，
            //    不在常规推荐流前几页，更不能依赖写死的历史 ID
            int limitedAdded = 0;
            for (String keyword : MemberCrawlPolicy.limitedSaleKeywords()) {
                if (CRAWL_GATE.isStopped()) {
                    break;
                }
                try {
                    JSONObject jo = parse(crawlRpc(MemberActionBudget.CAT_EXCHANGE_SEARCH,
                            "limitedSearch:" + keyword, 4,
                            () -> AntMemberRpcCall.searchMemberBenefit(keyword, 1, 40)));
                    JSONArray list = jo == null ? null : jo.optJSONArray("entityInfoList");
                    if (list != null) {
                        for (int i = 0; i < list.length(); i++) {
                            JSONObject entity = list.optJSONObject(i);
                            JSONObject benefitInfo = entity == null ? null : entity.optJSONObject("benefitInfo");
                            if (benefitInfo == null) {
                                benefitInfo = entity;
                            }
                            if (benefitInfo == null) {
                                continue;
                            }
                            int before = MemberBenefitIdMap.getMap().size();
                            parseAndAddBenefitObject(benefitInfo);
                            limitedAdded += MemberBenefitIdMap.getMap().size() - before;
                            String name = benefitInfo.optString("name",
                                    benefitInfo.optString("displayName", ""));
                            String hours = MemberCrawlPolicy.parseHoursFromText(name);
                            if (!hours.isEmpty()) {
                                MemberBenefitIdMap.mergeGrabHours(
                                        benefitInfo.optString("benefitId"), hours);
                            }
                        }
                    }
                } catch (Throwable t) {
                    Log.err(TAG, "限时抢购搜索补充 err " + keyword, t);
                }
            }
            if (limitedAdded > 0) {
                Log.i(TAG, "限时抢购定向搜索收录 " + limitedAdded + " 件");
            }

            MemberBenefitIdMap.save(userId);
            persistOnlineSnapshot();
            Log.i(TAG, (GATE.isStopped() || CRAWL_GATE.isStopped() ? "拉库提前结束（闸门熔断），累计权益 "
                    : "拉库完成，累计权益 ") + MemberBenefitIdMap.getMap().size());
        } catch (Throwable t) {
            Log.err(TAG, "fetchDynamicBenefits err:", t);
        }
    }

    /** 本轮全量拉库实际看到的 benefitId：用于区分「在售」与「已下架」 */
    private static final Set<String> crawlSeen = new LinkedHashSet<>();
    /** 在售快照文件名：App 侧读它给下架商品打标 */
    public static final String ONLINE_FILE = "member-benefit-online.json";
    /** 连续多久没再翻到才认定下架：拉库每轮只看推荐流的一部分，单轮没得见不等于下架 */
    private static final long ONLINE_TTL_MS = 7L * 24 * 60 * 60 * 1000;

    /**
     * 落盘「在售快照」并和上一轮比对。
     *
     * <p>一次拉库拿不到全量在售：分类流每类只翻前 2 页、积分区间每段只取 30 件，
     * 推荐排序每轮还会变，同一个商品这轮翻到、下轮没翻到都属正常。
     * 旧实现直接拿「本轮看到的」当在售全集，于是每轮都报出上百件假下架
     * （实机 13:46 出现「新增174件，下架168件」，并不是商品真下架）。
     * 现在累计在售集合、记录每个商品最后一次翻到的时刻，
     * 只有连续 {@link #ONLINE_TTL_MS} 没再翻到才算真的下架。
     */
    private static void persistOnlineSnapshot() {
        try {
            java.util.Map<String, Long> old = readSnapshotSeen();
            // 本轮一件都没拉到（限流/会话失效/宿主重启中）时不能写空快照：
            // 否则一次失败就会把上一批在售商品全判成下架，App 侧权益列表跟着空掉
            // （实机 02:04 曾出现「新增0件，下架441件」）。
            if (crawlSeen.isEmpty() && !old.isEmpty()) {
                Log.record("会员兑换📋本轮未拉到权益，保留上一版在售快照（" + old.size() + "件）");
                return;
            }
            long now = System.currentTimeMillis();
            java.util.Map<String, Long> seen = new java.util.LinkedHashMap<>(old);
            int added = 0;
            for (String id : crawlSeen) {
                if (seen.put(id, now) == null) {
                    added++;
                }
            }
            int removed = 0;
            Iterator<java.util.Map.Entry<String, Long>> it = seen.entrySet().iterator();
            while (it.hasNext()) {
                java.util.Map.Entry<String, Long> entry = it.next();
                if (entry.getValue() >= now) {
                    continue;
                }
                if (now - entry.getValue() > ONLINE_TTL_MS) {
                    it.remove();
                    removed++;
                }
            }
            JSONObject seenJo = new JSONObject();
            for (java.util.Map.Entry<String, Long> entry : seen.entrySet()) {
                seenJo.put(entry.getKey(), entry.getValue());
            }
            JSONObject root = new JSONObject();
            root.put("time", now);
            root.put("seen", seenJo);
            if (!WriteResultPolicy.isSaved(FileUtil.write2File(root.toString(), new File(FileUtil.MAIN_DIRECTORY_FILE, ONLINE_FILE)))) {
                Log.err(TAG, WriteResultPolicy.failedText("会员兑换在售快照"));
            }

            if (added > 0 || removed > 0) {
                Log.record("会员兑换📋在售快照：新增" + added + "件，确认下架" + removed
                        + "件（累计" + seen.size() + "件）");
            } else {
                Log.i(TAG, "在售快照：与历史一致（累计" + seen.size() + "件）");
            }
        } catch (Throwable t) {
            Log.err(TAG, "persistOnlineSnapshot err:", t);
        }
    }

    /** 读上一版在售快照：id → 最后一次翻到的时刻；没有或损坏返回空表。 */
    private static java.util.Map<String, Long> readSnapshotSeen() {
        java.util.Map<String, Long> seen = new java.util.LinkedHashMap<>();
        try {
            File f = new File(FileUtil.MAIN_DIRECTORY_FILE, ONLINE_FILE);
            if (!f.exists()) {
                return seen;
            }
            JSONObject root = new JSONObject(FileUtil.readFromFile(f));
            JSONObject stored = root.optJSONObject("seen");
            if (stored != null) {
                Iterator<String> keys = stored.keys();
                while (keys.hasNext()) {
                    String id = keys.next();
                    long at = stored.optLong(id, 0L);
                    if (at > 0) {
                        seen.put(id, at);
                    }
                }
                return seen;
            }
            // 旧版只存 id 列表：时间未知，按快照落盘时间兜底，避免升级瞬间整批被判过期
            long stamp = root.optLong("time", f.lastModified());
            JSONArray arr = root.optJSONArray("ids");
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    String id = arr.optString(i);
                    if (!id.isEmpty()) {
                        seen.put(id, stamp);
                    }
                }
            }
        } catch (Throwable t) {
            Log.err(TAG, "readSnapshotSeen err:", t);
        }
        return seen;
    }

    /** 在售商品 id 集合；没有或损坏返回空集。 */
    public static Set<String> readOnlineSnapshot() {
        return new LinkedHashSet<>(readSnapshotSeen().keySet());
    }

    /**
     * 爬取单个专区/闪蝶分类：queryShandieEntityList 翻页拉取（每页 50 条），不足一页即止。
     *
     * @return 新增收录数量
     */
    public static int crawlShandieZoneByDeliveryId(String deliveryId, int pages) {
        int added = 0;
        try {
            for (int page = 1; page <= pages; page++) {
                if (GATE.isStopped()) {
                    break;
                }
                final int pageNum = page;
                JSONObject jo = parse(rpc(MemberActionBudget.CAT_EXCHANGE_BROWSE,
                        "shandie:" + deliveryId + ":" + pageNum, 4,
                        () -> AntMemberRpcCall.queryShandieEntityList(
                                Collections.singletonList(deliveryId), null, null, pageNum, 50)));
                if (jo == null || !jo.optBoolean("success", false)) {
                    break;
                }
                JSONArray benefits = jo.optJSONArray("benefits");
                if (benefits == null || benefits.length() == 0) {
                    break;
                }
                int before = MemberBenefitIdMap.getMap().size();
                for (int i = 0; i < benefits.length(); i++) {
                    parseAndAddBenefitObject(benefits.optJSONObject(i));
                }
                added += MemberBenefitIdMap.getMap().size() - before;
                if (benefits.length() < 50) {
                    break;
                }
            }
        } catch (Throwable t) {
            Log.err(TAG, "crawlShandieZoneByDeliveryId err:", t);
        }
        return added;
    }

    /**
     * 解析权益列表 JSON 并收录（递归收集 benefitInfo 节点）。
     * 名称 + 详情（itemId/strategyType/point/yuan/grabHour/pic）双表收录。
     */
    public static void parseAndAddBenefit(String raw) {
        try {
            if (raw == null || raw.isEmpty()) {
                return;
            }
            JSONObject root = new JSONObject(raw);
            if (!MessageUtil.checkResultCode(TAG, root)) {
                return;
            }
            JSONObject data = root.optJSONObject("data");
            if (data != null) {
                collectBenefitFromObject(data);
            }
            collectBenefitFromObject(root);
        } catch (Throwable t) {
            Log.err(TAG, "parseAndAddBenefit err:", t);
        }
    }

    /**
     * 收录单个权益对象（briefConfigInfos / benefits / benefitInfo / benefitDetail 等数组或节点元素）。
     * 单条对象通常无 resultCode，不能走 parseAndAddBenefit 的校验入口。
     */
    public static void parseAndAddBenefitObject(JSONObject obj) {
        try {
            if (obj == null) {
                return;
            }
            collectBenefitFromObject(obj);
        } catch (Throwable t) {
            Log.err(TAG, "parseAndAddBenefitObject err:", t);
        }
    }

    private static void collectBenefitFromObject(JSONObject obj) {
        if (obj == null) {
            return;
        }
        // 对象本身就是单条权益（briefConfigInfos / benefits 数组元素）时直接收录
        if (obj.has("benefitId") && obj.has("name")) {
            addBenefitFromInfo(obj);
        }
        JSONArray entityInfoList = obj.optJSONArray("entityInfoList");
        if (entityInfoList != null) {
            for (int i = 0; i < entityInfoList.length(); i++) {
                JSONObject entity = entityInfoList.optJSONObject(i);
                if (entity == null) {
                    continue;
                }
                JSONObject benefitInfo = entity.optJSONObject("benefitInfo");
                if (benefitInfo == null) {
                    benefitInfo = entity;
                }
                addBenefitFromInfo(benefitInfo);
            }
        }
        // 其它可能承载列表的字段（导航/闪蝶/搜索结果）
        JSONArray benefitList = obj.optJSONArray("benefitList");
        if (benefitList != null) {
            for (int i = 0; i < benefitList.length(); i++) {
                JSONObject info = benefitList.optJSONObject(i);
                if (info != null) {
                    addBenefitFromInfo(info);
                }
            }
        }
        Iterator<String> keys = obj.keys();
        while (keys.hasNext()) {
            String key = keys.next();
            Object v = obj.opt(key);
            if (v instanceof JSONArray && !"topIds".equals(key) && !"deliveryIdList".equals(key) && !"entityIdList".equals(key)) {
                JSONArray arr = (JSONArray) v;
                for (int i = 0; i < arr.length(); i++) {
                    Object item = arr.opt(i);
                    if (item instanceof JSONObject) {
                        JSONObject inner = (JSONObject) item;
                        if (inner.has("benefitInfo") || (inner.has("benefitId") && inner.has("name"))) {
                            collectBenefitFromObject(inner);
                        }
                    }
                }
            } else if (v instanceof JSONObject) {
                JSONObject inner = (JSONObject) v;
                if (inner.has("benefitInfo") || (inner.has("benefitId") && inner.has("name"))) {
                    collectBenefitFromObject(inner);
                }
            }
        }
    }

    private static void addBenefitFromInfo(JSONObject benefitInfo) {
        try {
            String benefitId = benefitInfo.optString("benefitId");
            if (benefitId.isEmpty()) {
                return;
            }
            crawlSeen.add(benefitId);
            String name = benefitInfo.optString("name");
            if (name.isEmpty()) {
                name = benefitInfo.optString("displayName");
            }
            String itemId = benefitInfo.optString("itemId");
            JSONObject price = benefitInfo.optJSONObject("pricePresentation");
            String strategyType = "";
            String point = "";
            String yuan = "";
            String grabHour = "-1";
            if (price != null) {
                strategyType = price.optString("strategyType");
                point = String.valueOf(price.optInt("point", 0));
                yuan = price.optString("yuan", "");
                if (price.has("grabHour")) {
                    grabHour = String.valueOf(price.optInt("grabHour", -1));
                }
            }
            // 价格兜底：pointPriceForDisplay / purePointForDisplay / 顶层 point/yuan
            if (point.isEmpty() || "0".equals(point)) {
                JSONObject pfd = benefitInfo.optJSONObject("pointPriceForDisplay");
                if (pfd != null) {
                    point = String.valueOf(pfd.optInt("minPoint", 0));
                    if (yuan.isEmpty()) {
                        yuan = pfd.optString("minAmount", "");
                    }
                }
            }
            if (point.isEmpty() || "0".equals(point)) {
                JSONObject ppd = benefitInfo.optJSONObject("purePointForDisplay");
                if (ppd != null) {
                    JSONObject primary = ppd.optJSONObject("primary");
                    if (primary != null) {
                        point = String.valueOf(primary.optInt("minPoint", 0));
                    }
                }
            }
            if (point.isEmpty() || "0".equals(point)) {
                point = String.valueOf(benefitInfo.optInt("point", 0));
            }
            if (yuan.isEmpty()) {
                yuan = benefitInfo.optString("yuan", benefitInfo.optString("cash", benefitInfo.optString("price", "")));
            }
            MemberBenefitIdMap.addBenefitDetail(benefitId, name, itemId, strategyType, point, yuan, grabHour, extractPicUrl(benefitInfo));
            // 服务端已不再稳定返回 grabHour，展示名里的「10点 / 20点」是识别场次的重要线索
            String hours = MemberCrawlPolicy.parseHoursFromText(name);
            if (!hours.isEmpty()) {
                MemberBenefitIdMap.mergeGrabHours(benefitId, hours);
            }
        } catch (Throwable t) {
            Log.err(TAG, "addBenefitFromInfo err:", t);
        }
    }

    /** 把活动入口识别到的开抢整点合并进商品详情，供 10/20 点筛选与秒杀候选使用。 */
    private static void stampActivityHours(JSONObject obj, String hours) {
        if (obj == null || hours == null || hours.isEmpty()) {
            return;
        }
        JSONObject info = obj.optJSONObject("benefitInfo");
        if (info == null) {
            info = obj;
        }
        String benefitId = info.optString("benefitId", "");
        if (!benefitId.isEmpty()) {
            MemberBenefitIdMap.mergeGrabHours(benefitId, hours);
        }
    }

    /** 兼容解析商品图片 URL：多个候选字段，取第一个非空。 */
    private static String extractPicUrl(JSONObject obj) {
        if (obj == null) {
            return "";
        }
        // 真实 RPC 响应图片字段：picUrls.coverUrlList[0] / picUrls.iconUrl（已由抓包明文确认）
        JSONObject picUrls = obj.optJSONObject("picUrls");
        if (picUrls != null) {
            JSONArray coverList = picUrls.optJSONArray("coverUrlList");
            if (coverList != null && coverList.length() > 0) {
                String v = coverList.optString(0, "");
                if (!v.isEmpty()) {
                    return normalizePicUrl(v);
                }
            }
            String icon = picUrls.optString("iconUrl", "");
            if (!icon.isEmpty() && !"null".equalsIgnoreCase(icon)) {
                return normalizePicUrl(icon);
            }
        }
        String[] candidates = {"picUrl", "imageUrl", "iconUrl", "logoUrl", "imgUrl", "mainPic", "cover", "headPic", "bannerUrl", "pictureUrl", "img", "thumb"};
        for (String c : candidates) {
            String v = obj.optString(c, "");
            if (!v.isEmpty() && !"null".equalsIgnoreCase(v)) {
                return normalizePicUrl(v);
            }
        }
        // 嵌套对象内再找一轮
        String[] subKeys = {"imageInfo", "picInfo", "icon", "logo", "cover", "imgInfo"};
        for (String sk : subKeys) {
            JSONObject sub = obj.optJSONObject(sk);
            if (sub != null) {
                String v = extractPicUrl(sub);
                if (!v.isEmpty()) {
                    return v;
                }
            }
        }
        return "";
    }

    /** 补齐相对协议：//xxx -> https://xxx */
    private static String normalizePicUrl(String url) {
        if (url == null || url.isEmpty()) {
            return url;
        }
        if (url.startsWith("//")) {
            return "https:" + url;
        }
        return url;
    }

    /* ==================== 兑换主流程 ==================== */

    /**
     * 查询当前可用积分；失败返回 -1。
     */
    public static int queryPointBalance() {
        return queryPointBalance(true);
    }

    /**
     * 查积分；{@code pace=false} 供整点补枪阶段使用：仍扣每日预算与受熔断约束，
     * 但不在请求后等待节拍（毫秒级时序路径不能被 350~600ms 等待拖慢）。
     */
    private static int queryPointBalance(boolean pace) {
        try {
            String raw = pace
                    ? rpc(MemberActionBudget.CAT_EXCHANGE_BALANCE, "balance", 60, AntMemberRpcCall::queryMemberInfo)
                    : rpcUrgent(MemberActionBudget.CAT_EXCHANGE_BALANCE, AntMemberRpcCall::queryMemberInfo);
            if (raw == null || raw.isEmpty()) {
                // 服务端偶发空响应（夜间/风控），直接跳过，避免 new JSONObject("") 抛解析异常刷日志
                Log.i(TAG, "queryMemberInfo 空响应，本轮跳过");
                return -1;
            }
            JSONObject jo = parse(raw);
            // 统一走会员侧成功口径：通用 checkResultCode 要求 desc="处理成功" 或 resultCode=200，
            // 会把 {"success":true,"pointBalance":...} 这类正常回包判失败，余额恒为 -1，
            // 进而让到账核实因「无法核对积分变化」把真实兑换误判成失败。
            if (!MemberResultPolicy.isExchangeSuccess(jo)) {
                Log.i(TAG, "queryMemberInfo 失败 " + (jo == null ? "空回包" : MemberResultPolicy.descOf(jo)));
                return -1;
            }
            // 兼容两种响应结构：优先 data 子对象，其次顶层（SJ 版为顶层 pointBalance）
            JSONObject data = jo.optJSONObject("data");
            int balance = -1;
            if (data != null) {
                balance = firstBalance(data, -1);
            }
            if (balance < 0) {
                balance = firstBalance(jo, -1);
            }
            if (data != null && balance < 0) {
                JSONObject result = data.optJSONObject("result");
                if (result != null) {
                    balance = firstBalance(result, -1);
                }
            }
            if (balance >= 0) {
                TodayLedger.snapshot("积分余额", balance + "积分");
                // 顺手回写跨进程账本，权益页/统计页无需再发 RPC 就能看到最新余额
                MemberPointLedger.updateBalance(UserIdMap.getCurrentUid(), balance);
            }
            return balance;
        } catch (Throwable t) {
            Log.err(TAG, "queryPointBalance err:", t);
            return -1;
        }
    }

    /** 从余额回包里按常见键名取非负积分；没有时返回 fallback。 */
    private static int firstBalance(JSONObject jo, int fallback) {
        if (jo == null) {
            return fallback;
        }
        for (String key : new String[]{"pointBalance", "availablePoint", "balance", "point", "points"}) {
            if (jo.has(key)) {
                int value = jo.optInt(key, -1);
                if (value >= 0) {
                    return value;
                }
            }
        }
        return fallback;
    }

    /**
     * 单品兑换。
     * 返回消耗积分；0 表示未兑换/失败。
     */
    public static int exchangeSingleTarget(String name, int pointBalance, int executeInterval) {
        try {
            GATE.beginRound();
            // 手动兑换同样以配置页最新的场次选择为准
            MemberBenefitIdMap.reloadChosenHours(UserIdMap.getCurrentUid());
            String benefitId = MemberBenefitIdMap.getBenefitId(name);
            if (benefitId == null) {
                benefitId = MemberBenefitIdMap.searchBenefitByKeyword(name);
            }
            if (benefitId == null) {
                Log.i(TAG, "未找到权益[" + name + "]，尝试搜索补全");
                parseAndAddBenefit(rpc(MemberActionBudget.CAT_EXCHANGE_SEARCH,
                        "search:" + name, 4,
                        () -> AntMemberRpcCall.searchMemberBenefit(name, 1, 20)));
                benefitId = MemberBenefitIdMap.getBenefitId(name);
                if (benefitId == null) {
                    benefitId = MemberBenefitIdMap.searchBenefitByKeyword(name);
                }
            }
            if (benefitId == null) {
                Log.i(TAG, "[" + name + "] 搜索后仍未收录，跳过");
                MemberExchangeStatusStore.record("name:" + name, name,
                        MemberExchangeStatusStore.STATE_SKIPPED, "权益库未收录", "");
                return 0;
            }
            String displayName = MemberBenefitIdMap.getRealName(benefitId);
            if (displayName == null || displayName.isEmpty()) {
                displayName = name;
            }
            // 与秒杀共用「每商品每日一次」的兑换结果：已确认兑换过的商品不再重复发请求，
            // 既避免白占当天名额，也让用户点「兑换」时立刻看到明确原因而不是等待一串失败日志
            if (!Status.canMemberPointExchangeBenefitToday(benefitId)) {
                MemberExchangeStatusStore.record(benefitId, displayName,
                        MemberExchangeStatusStore.STATE_SKIPPED, "今日已兑换", "");
                Log.i(TAG, "[" + name + "] 今日已兑换，跳过");
                return 0;
            }

            // 开抢整点还没到就不发请求：服务端对未开抢商品可能回 SUCCESS 但不发货，
            // 用户会看到「兑换成功」却查不到东西，还白白占用当天的兑换次数
            int nowHour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
            String grabHourText = MemberGrabRules.effectiveHour(
                    MemberBenefitIdMap.getChosenHours(benefitId), MemberBenefitIdMap.getGrabHour(benefitId));
            if (MemberGrabRules.notStartedYet(grabHourText, nowHour)) {
                MemberExchangeStatusStore.record(benefitId, displayName,
                        MemberExchangeStatusStore.STATE_SKIPPED,
                        MemberGrabRules.grabHour(grabHourText) + "点开抢，未到时间", "");
                Log.record("会员兑换[" + name + "]#限定"
                        + MemberGrabRules.grabHour(grabHourText)
                        + "点开抢，现在" + nowHour + "点还没开始，已跳过（到点会自动参与）");
                return 0;
            }

            // 详情缺失时补详情
            if (MemberBenefitIdMap.getItemId(benefitId).isEmpty()) {
                final String lookupId = benefitId;
                parseAndAddBenefit(rpc(MemberActionBudget.CAT_EXCHANGE_DETAIL,
                        "detail:" + lookupId, 4,
                        () -> AntMemberRpcCall.querySingleBenefitDetail(lookupId)));
            }

            String itemId = MemberBenefitIdMap.getItemId(benefitId);
            // strategyType 只用来判断兑换方式，服务端不给时由 MemberGrabRules 按现金价推断，
            // 不能当硬前提：把它当门禁时所有商品都会被判「详情不足」而永远不发请求
            String strategyType = MemberGrabRules.exchangeType(
                    MemberBenefitIdMap.getStrategyType(benefitId), MemberBenefitIdMap.getYuan(benefitId));
            if (itemId.isEmpty()) {
                MemberExchangeStatusStore.record(benefitId, displayName,
                        MemberExchangeStatusStore.STATE_SKIPPED, "详情不足（缺少 itemId）", "");
                Log.i(TAG, "[" + name + "] 详情不足（itemId 为空），跳过");
                return 0;
            }

            int point = parsePositive(MemberBenefitIdMap.getPoint(benefitId));
            String yuan = MemberBenefitIdMap.getYuan(benefitId);
            if ("POINT_CASH_PAY".equalsIgnoreCase(strategyType) || isPositiveAmount(yuan)) {
                // 混合支付：需现金（yuan>0）或 POINT_CASH_PAY 策略，走官方 LinkMall 收银台调起
                return startMixedPayment(name, benefitId, itemId, point, pointBalance);
            }
            if (point > 0 && pointBalance > 0 && point > pointBalance) {
                MemberExchangeStatusStore.record(benefitId, displayName,
                        MemberExchangeStatusStore.STATE_FAILED,
                        "积分不足：需" + point + "，现有" + pointBalance, "");
                TodayLedger.failure("兑换[" + name + "]积分不足：需" + point + "，现有" + pointBalance);
                Log.i(TAG, "[" + name + "] 积分不足 need=" + point + " have=" + pointBalance);
                return 0;
            }

            final String exchangeBenefitId = benefitId;
            final String exchangeItemId = itemId;
            final String exchangeStrategy = strategyType;
            final String exchangeYuan = yuan;
            // 手动点击走独立预算：不和后台任务抢 exchange.action 的 20 次额度
            String actionCategory = Boolean.TRUE.equals(MANUAL_ROUND.get())
                    ? MemberActionBudget.CAT_EXCHANGE_MANUAL : MemberActionBudget.CAT_EXCHANGE_ACTION;
            JSONObject jo = parse(rpcItem(actionCategory,
                    "exchange:" + exchangeBenefitId, 3,
                    () -> AntMemberRpcCall.exchangeMemberBenefit(
                            exchangeBenefitId, exchangeItemId, exchangeStrategy, exchangeYuan)));
            if (jo == null) {
                String reason = blockReason();
                MemberExchangeStatusStore.record(benefitId, displayName,
                        MemberExchangeStatusStore.STATE_FAILED,
                        reason.isEmpty() ? "服务端未返回结果，稍后可重试" : reason, "");
                Log.i(TAG, "[" + name + "] 兑换请求被拦下或空回包，跳过：" + reason);
                return 0;
            }
            if (MemberResultPolicy.isExchangeSuccess(jo)) {
                GrantOutcome granted = verifyGrant(name, point, pointBalance, jo, true);
                if (granted == GrantOutcome.NOT_GRANTED) {
                    MemberExchangeStatusStore.record(benefitId, displayName,
                            MemberExchangeStatusStore.STATE_FAILED, "回执成功但积分未扣减", "");
                    TodayLedger.failure("兑换[" + name + "]回执成功但积分未扣减，判定未实际兑换");
                    return 0;
                }
                if (granted == GrantOutcome.UNVERIFIED) {
                    // 回执明确成功，但既没有订单号也无法核对积分变化（余额查询失败/延迟）：
                    // 不写成「失败」，也不写今日已兑阻断重试，记「待核实到账」让用户在卡片上看到真相。
                    MemberExchangeStatusStore.record(benefitId, displayName,
                            MemberExchangeStatusStore.STATE_PENDING, "回执成功，待核实到账", "");
                    TodayLedger.pending("兑换[" + name + "]回执成功，未拿到订单号且积分查询失败，请在支付宝兑换记录确认");
                    Log.record("会员积分兑换[" + name + "]#回执成功，待核实到账，请到支付宝兑换记录确认");
                    return 0;
                }
                Status.memberPointExchangeBenefitToday(benefitId);
                MemberExchangeStatusStore.record(benefitId, displayName,
                        MemberExchangeStatusStore.STATE_SUCCESS, "消耗 " + point + " 积分",
                        MemberExchangeStatusStore.extractTradeNo(jo));
                TodayLedger.actual("积分兑换商品", 1, "件", "[" + name + "]纯积分兑换成功，实耗"
                        + point + "积分");
                TodayLedger.actual("兑换消耗积分", point, "积分", null);
                Log.other("会员积分兑换[" + name + "]#花费[" + point + "积分]");
                return point;
            }

            // 失败回退：切换 POINT_CASH_PAY 再试一次（PARAM_ILLEGAL 切换策略）
            String resultCode = MemberResultPolicy.codeOf(jo);
            if ("PARAM_ILLEGAL".equals(resultCode) || "SYSTEM_ERROR".equals(resultCode)) {
                Log.i(TAG, "[" + name + "] " + strategyType + " 失败(" + resultCode + ")，尝试 POINT_CASH_PAY");
                JSONObject jo2 = parse(rpcItem(actionCategory,
                        "exchangeFallback:" + exchangeBenefitId, 3,
                        () -> AntMemberRpcCall.exchangeMemberBenefit(
                                exchangeBenefitId, exchangeItemId, "POINT_CASH_PAY", exchangeYuan)));
                if (jo2 != null && MemberResultPolicy.isExchangeSuccess(jo2)) {
                    Status.memberPointExchangeBenefitToday(benefitId);
                    MemberExchangeStatusStore.record(benefitId, displayName,
                            MemberExchangeStatusStore.STATE_PENDING, "已转混合支付，待付款", "");
                    TodayLedger.pending("[" + name + "]已切换混合支付并待付款，需" + point
                            + "积分；未计为实际消耗");
                    Log.other("会员积分兑换[" + name + "]#切换混合支付成功，需人工完成支付");
                    return point;
                }
            }
            MemberExchangeStatusStore.record(benefitId, displayName,
                    MemberExchangeStatusStore.STATE_FAILED,
                    codeText(resultCode) + (jo.optString("desc").isEmpty() ? "" : "：" + jo.optString("desc")),
                    "");
            TodayLedger.failure("兑换[" + name + "]：" + resultCode + " " + jo.optString("desc"));
            Log.i(TAG, "[" + name + "] 兑换失败 " + resultCode + " " + jo.optString("desc"));
        } catch (Throwable t) {
            Log.err(TAG, "exchangeSingleTarget err:", t);
        }
        return 0;
    }

    /* ==================== 混合支付（LinkMall 收银台调起） ==================== */

    /** 判断现金金额是否非 0（null/空/0/0.0/0.00 视为纯积分）。 */
    private static boolean isPositiveAmount(String yuan) {
        return yuan != null && !yuan.isEmpty()
                && !"0".equals(yuan) && !"0.0".equals(yuan) && !"0.00".equals(yuan);
    }

    /** 到账核实三态：确认到账 / 明确未到账 / 回执成功但暂时无法核实。 */
    private enum GrantOutcome {
        GRANTED,
        NOT_GRANTED,
        UNVERIFIED
    }

    /**
     * 核对兑换是否真的到账。
     *
     * <p>服务端对「未到开抢时间 / 已抢光」的商品也可能回 resultCode=SUCCESS，
     * 但积分不会扣、兑换记录里也不会生成订单。旧逻辑只看回执就把商品算成已兑换，
     * 用户看到「兑换成功」却查不到东西。这里优先拿订单证据或积分扣减；
     * 若回执成功但余额查询失败，不再一律记为「失败」打击用户，而是返回 {@link GrantOutcome#UNVERIFIED}
     * 由调用方展示「回执成功，待核实到账」，既不误报失败也不提前锁死今日已兑。
     *
     * @param point         本单应扣积分；<=0 表示无积分商品
     * @param beforeBalance 兑换前积分余额；<0 表示未知
     * @param pace          false 用于整点补枪：回查积分也不等待节拍，避免拖慢下一枪
     */
    private static GrantOutcome verifyGrant(String label, int point, int beforeBalance, JSONObject jo,
                                            boolean pace) {
        if (hasOrderEvidence(jo) || MemberResultPolicy.isAlreadyExchanged(jo)) {
            return GrantOutcome.GRANTED;
        }
        int before = beforeBalance;
        if (before < 0) {
            before = queryPointBalance(pace);
            if (before < 0) {
                Log.record("会员积分兑换[" + label + "]#回执成功但没有订单号且兑换前积分未知，待核实到账");
                return GrantOutcome.UNVERIFIED;
            }
        }
        if (point <= 0) {
            Log.record("会员积分兑换[" + label + "]#回执成功但无积分扣除且没有订单号，待核实到账");
            return GrantOutcome.UNVERIFIED;
        }
        int after = queryPointBalance(pace);
        if (after < 0) {
            Log.record("会员积分兑换[" + label + "]#回执成功但积分查询失败，待核实到账");
            return GrantOutcome.UNVERIFIED;
        }
        if (after <= before - point) {
            return GrantOutcome.GRANTED;
        }
        Log.record("会员积分兑换[" + label + "]#回执成功但积分未扣减（" + before + "→" + after
                + "），判定未实际兑换，已跳过后续动作");
        return GrantOutcome.NOT_GRANTED;
    }

    /** 响应里是否带订单号：有订单号说明服务端确实生成了兑换单。 */
    private static boolean hasOrderEvidence(JSONObject jo) {
        if (jo == null) {
            return false;
        }
        for (String key : new String[]{"orderId", "bizOrderNo", "tradeNo", "orderNo", "bizNo",
                "subOrderId", "orderIdStr", "exchangeOrderId"}) {
            String value = jo.optString(key, "");
            if (!value.isEmpty() && !"0".equals(value)) {
                return true;
            }
        }
        JSONObject data = jo.optJSONObject("data");
        if (data != null && hasOrderEvidence(data)) {
            return true;
        }
        JSONObject result = jo.optJSONObject("result");
        return result != null && hasOrderEvidence(result);
    }

    /**
     * 混合支付实物商品：通过官方 LinkMall 通道发起下单并拉起支付宝收银台。
     * POINT_CASH_PAY 分支：
     * 取 skuInfoList 中可售 skuId（无则回退 benefitDetail.skuList[0]），
     * 构造 alipays:// 链接后以 NEW_TASK 拉起；返回消耗积分，失败返回 0。
     */
    private static int startMixedPayment(String name, String benefitId, String itemId, int point, int pointBalance) {
        try {
            String yuan = MemberBenefitIdMap.getYuan(benefitId);
            if (point > 0 && pointBalance > 0 && point > pointBalance) {
                MemberExchangeStatusStore.record(benefitId, name,
                        MemberExchangeStatusStore.STATE_FAILED,
                        "积分不足：需" + point + "，现有" + pointBalance, "");
                TodayLedger.failure("混合支付[" + name + "]积分不足：需" + point + "，现有" + pointBalance);
                Log.i(TAG, "[" + name + "] 积分不足 need=" + point + " have=" + pointBalance);
                return 0;
            }
            // 收银台只负责把页面拉起来，订单要用户在支付宝里确认后才生成。
            // 同一商品短时间内不重复拉页面，否则每补一枪就弹一次。
            // 再加一层当日标记：拉起收银台会把支付宝切到前台，宿主可能被重建而丢掉内存里的时间戳，
            // 只靠 30 分钟窗口仍会重复弹，所以同一天同一商品只调起一次。
            String checkoutFlag = "member::checkout::" + benefitId;
            if (Status.hasFlagToday(checkoutFlag)) {
                MemberExchangeStatusStore.record(benefitId, name,
                        MemberExchangeStatusStore.STATE_PENDING, "收银台已调起，待人工付款", "");
                Log.i(TAG, "[" + name + "] 今日已调起过收银台，等人工确认，不再重复拉起");
                return 0;
            }
            Long openedAt = mixedCheckoutOpened.get(benefitId);
            long now = System.currentTimeMillis();
            if (openedAt != null && now - openedAt < MIXED_CHECKOUT_REOPEN_MS) {
                MemberExchangeStatusStore.record(benefitId, name,
                        MemberExchangeStatusStore.STATE_PENDING, "收银台已调起，待人工付款", "");
                Log.i(TAG, "[" + name + "] 本场已调起过收银台，等人工确认，不重复拉起");
                return 0;
            }
            Log.record("会员积分[" + name + "]为混合支付实物商品(需" + point + "积分 + " + yuan + "元)，尝试调起官方收银台");

            JSONObject jo = parse(rpc(MemberActionBudget.CAT_EXCHANGE_DETAIL,
                    "mixedDetail:" + benefitId, 3,
                    () -> AntMemberRpcCall.querySingleBenefitDetail(benefitId)));
            if (jo == null) {
                MemberExchangeStatusStore.record(benefitId, name,
                        MemberExchangeStatusStore.STATE_FAILED, "混合支付详情获取失败", "");
                Log.i(TAG, "[" + name + "] 混合支付详情被门控拒绝或空回包，跳过");
                return 0;
            }
            String skuId = pickSkuId(jo);
            boolean hasSku = !skuId.isEmpty();
            if (!hasSku) {
                // 详情接口只按 benefitId 查询，多数混合支付商品回包里根本没有 sku 列表
                // （实测只有 benefitDetail 主体，甚至回 PARAM_ILLEGAL），
                // 此时不再直接放弃：LinkMall 商品页允许只带 itemId，规格在页面里选。
                Log.i(TAG, "[" + name + "] 详情未给 skuId，改按 itemId 打开商品页；详情键=" + keyTree(jo));
            } else {
                Log.i(TAG, "[" + name + "] 混合支付 skuId=" + skuId);
            }
            if (!launchScheme(createAliyunLink(itemId, skuId, point))) {
                MemberExchangeStatusStore.record(benefitId, name,
                        MemberExchangeStatusStore.STATE_FAILED, "收银台调起失败", "");
                Log.i(TAG, "[" + name + "] 混合支付收银台调起失败");
                return 0;
            }
            if (!hasSku) {
                // 裸商品页只是「把页面拉起来」，规格还得用户在页面里自己选，收银台也还没出现：
                // 不能算「已调起」，否则当日标记 + 30 分钟静默会让这一次空白调起堵死这一整天。
                MemberExchangeStatusStore.record(benefitId, name,
                        MemberExchangeStatusStore.STATE_PENDING,
                        "已打开商品页（详情未给规格），请在页面内选规格下单", "");
                Log.record("会员兑换[" + name + "]详情未给规格，已打开商品页：请在页面里选规格后付款");
                return 0;
            }
            mixedCheckoutOpened.put(benefitId, now);
            Status.flagToday(checkoutFlag);
            MemberExchangeStatusStore.record(benefitId, name,
                    MemberExchangeStatusStore.STATE_PENDING, "收银台已调起，待付款", "");
            TodayLedger.pending("[" + name + "]收银台已调起，待人工确认支付" + point + "积分"
                    + (yuan != null && !yuan.isEmpty() ? " + " + yuan + "元" : "")
                    + "；未确认前不计成功");
            // 只是拉起收银台：不写今日已兑、不计成功、不进设备级静默
            Log.record("会员兑换[" + name + "]已调起官方收银台：请在支付宝确认订单并完成支付#"
                    + "订单以「我的-会员积分-兑换记录」为准，未确认前不算兑换成功");
            return 0;
        } catch (Throwable t) {
            Log.err(TAG, "startMixedPayment err:", t);
        }
        return 0;
    }

    /** 从详情响应中选取可售 skuId；无 skuInfoList 时回退 benefitDetail.skuList[0]。 */
    private static String pickSkuId(JSONObject jo) {
        try {
            JSONObject itemInfo = jo.optJSONObject("itemInfo");
            if (itemInfo != null) {
                JSONArray skus = itemInfo.optJSONArray("skuInfoList");
                if (skus != null && skus.length() > 0) {
                    for (int i = 0; i < skus.length(); i++) {
                        JSONObject sku = skus.optJSONObject(i);
                        if (sku == null) {
                            continue;
                        }
                        if (sku.optBoolean("canSell", true)) {
                            String sid = sku.optString("skuId", "");
                            if (!sid.isEmpty() && !"0".equals(sid)) {
                                return sid;
                            }
                        }
                    }
                }
            }
            JSONObject bd = jo.optJSONObject("benefitDetail");
            if (bd != null) {
                JSONArray skuList = bd.optJSONArray("skuList");
                if (skuList != null && skuList.length() > 0) {
                    JSONObject first = skuList.optJSONObject(0);
                    if (first != null) {
                        return first.optString("skuId", "");
                    }
                }
            }
        } catch (Throwable t) {
            Log.err(TAG, "pickSkuId err:", t);
        }
        return "";
    }

    /**
     * 把响应压成「键路径」串写日志：只列键名与容器类型，不带具体值。
     * 之前的做法是截断前 800 字原文，sku 段在后面反而永远看不到。
     */
    private static String keyTree(Object node) {
        StringBuilder sb = new StringBuilder();
        appendKeys(node, "", sb, 0);
        return sb.length() > 600 ? sb.substring(0, 600) + "..." : sb.toString();
    }

    private static void appendKeys(Object node, String prefix, StringBuilder sb, int depth) {
        if (node == null || depth > 2 || sb.length() > 600) {
            return;
        }
        if (node instanceof org.json.JSONObject) {
            org.json.JSONObject jo = (org.json.JSONObject) node;
            for (java.util.Iterator<String> it = jo.keys(); it.hasNext(); ) {
                String key = it.next();
                Object value = jo.opt(key);
                if (value instanceof org.json.JSONObject) {
                    sb.append(prefix).append(key).append("{} ");
                    appendKeys(value, prefix + key + ".", sb, depth + 1);
                } else if (value instanceof org.json.JSONArray) {
                    org.json.JSONArray arr = (org.json.JSONArray) value;
                    sb.append(prefix).append(key).append("[").append(arr.length()).append("] ");
                    if (arr.length() > 0) {
                        appendKeys(arr.opt(0), prefix + key + "[0].", sb, depth + 1);
                    }
                } else {
                    sb.append(prefix).append(key).append(" ");
                }
            }
        }
    }

    /** 构造官方 LinkMall 混合支付链接。skuId 为空时只带 itemId，规格交给收银台选。 */
    private static String createAliyunLink(String itemId, String skuId, int point) {
        try {
            String id = itemId.trim();
            String sku = skuId == null ? "" : skuId.trim();
            String orderItem = "{\"itemId\":\"" + id + "\""
                    + (sku.isEmpty() ? "" : ",\"skuId\":\"" + sku + "\"")
                    + ",\"number\":1}";
            String orderItems = URLEncoder.encode("[" + orderItem + "]", "UTF-8");
            String lmPages = "https://pages.tmall.com/wow/wt/act/lm-pages?" + ("wh_page=buy&orderItems=" + orderItems + "&verifyPoint=" + point + "&env=");
            String goToUrl = "https://pages.tmall.com/wow/z/wt/act/alipay-login?goToUrl=" + URLEncoder.encode(lmPages, "UTF-8");
            return "alipays://platformapi/startapp?appId=20000067&backBehavior=back&showOptionMenu=NO&url=" + URLEncoder.encode(goToUrl, "UTF-8");
        } catch (Throwable t) {
            Log.err(TAG, "createAliyunLink err:", t);
            return "";
        }
    }

    /** 以 NEW_TASK 拉起外部链接。 */
    private static boolean launchScheme(String url) {
        try {
            Context context = ApplicationHook.getContext();
            if (context == null || url == null || url.isEmpty()) {
                return false;
            }
            Intent intent = new Intent("android.intent.action.VIEW", Uri.parse(url));
            intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(intent);
            return true;
        } catch (Throwable t) {
            Log.err(TAG, "launchScheme err:", t);
            return false;
        }
    }

    /* ==================== 扩展功能-会员兑换页入口 ==================== */

    /**
     * 秒杀自检：不真发兑换，只把关键链路跑一遍并汇报数据，
     * 让用户在下一次整点前就能判断「到底有没有准备好」，而不是靠猜。
     */
    public static void selfTest() {
        try {
            GATE.beginRound();
            long t0 = System.currentTimeMillis();
            int balance = queryPointBalance();
            long rtt = System.currentTimeMillis() - t0;
            calibrateServerClock();
            int hour = nextSecKillHour();
            buildSecKillCandidates(hour, true);
            StringBuilder sb = new StringBuilder("会员兑换🔍自检：");
            sb.append("可用积分").append(balance < 0 ? "未知" : balance)
                    .append("#RPC往返").append(rtt).append("ms")
                    .append("#校时").append(serverOffsetKnown ? serverOffsetMs + "ms" : "未取到服务端时间")
                    .append("#目标整点").append(hour).append("点")
                    .append("#候选").append(secKillCandidates.size()).append("件")
                    .append("#预计首枪触达≈").append(rtt / 2).append("ms");
            long[] window = stockWindow();
            sb.append("#库存刷新").append(window[0] / 1000).append("s前~").append(window[1] / 1000)
                    .append("s后每").append(window[2] / 1000).append("s");
            if (secKillCandidates.isEmpty()) {
                sb.append("#提示：候选为0，先跑一轮[会员积分|兑换权益]拉库");
            }
            Log.record(sb.toString());
        } catch (Throwable t) {
            Log.err(TAG, "selfTest err:", t);
        }
    }

    /** 配置里最近的一个秒杀整点；没配时返回当前小时。 */
    private static int nextSecKillHour() {
        try {
            AntMember member = Model.getModel(AntMember.class);
            if (member == null) {
                return Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
            }
            String times = secKillTimesFor(member);
            if (times != null) {
                for (String part : times.split("[,，;；]")) {
                    String t = part.trim();
                    if (t.isEmpty()) {
                        continue;
                    }
                    int h = Integer.parseInt(t.split(":")[0].trim());
                    if (h >= 0 && h <= 23) {
                        return h;
                    }
                }
            }
        } catch (Throwable ignored) {
            // 配置异常时退回当前小时
        }
        return Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
    }

    /** 配置里最晚的秒杀整点；没配或解析失败返回 -1。 */
    private static int lastSecKillHour() {
        try {
            AntMember member = Model.getModel(AntMember.class);
            if (member == null) {
                return -1;
            }
            String times = secKillTimesFor(member);
            if (times == null) {
                return -1;
            }
            int max = -1;
            for (String part : times.split("[,，;；]")) {
                String t = part.trim();
                if (t.isEmpty()) {
                    continue;
                }
                int h = Integer.parseInt(t.split(":")[0].trim());
                if (h >= 0 && h <= 23 && h > max) {
                    max = h;
                }
            }
            return max;
        } catch (Throwable ignored) {
            return -1;
        }
    }

    /** 「10点/20点开抢」页点拉取：全量刷新权益库，App 侧随后从 MemberBenefitIdMap 重新渲染列表。 */
    public static void refreshGrabList() {
        try {
            int before = MemberBenefitIdMap.getMap().size();
            fetchDynamicBenefits();
            MemberBenefitIdMap.save(UserIdMap.getCurrentUid());
            int added = Math.max(0, MemberBenefitIdMap.getMap().size() - before);
            Log.record("会员兑换📋商品列表已刷新#新增" + added + "件#累计"
                    + MemberBenefitIdMap.getMap().size() + "件权益");
        } catch (Throwable t) {
            Log.err(TAG, "refreshGrabList err:", t);
        }
    }

    /**
     * 按商品名称向服务端搜索，并把命中的权益收录进权益库。
     * <p>给「权益列表-手动添加」用：用户只填商品名称时由宿主代查 benefitId，
     * App 进程发不了这个 RPC，只能由这里执行后写回共享的权益库文件。
     */
    public static void searchBenefitByName(String keyword) {
        try {
            if (keyword == null || keyword.trim().isEmpty()) {
                return;
            }
            GATE.beginRound();
            String name = keyword.trim();
            parseAndAddBenefit(rpc(MemberActionBudget.CAT_EXCHANGE_SEARCH,
                    "search:" + name, 4,
                    () -> AntMemberRpcCall.searchMemberBenefit(name, 1, 20)));
            MemberBenefitIdMap.save(UserIdMap.getCurrentUid());
            String benefitId = MemberBenefitIdMap.getBenefitId(name);
            if (benefitId == null) {
                benefitId = MemberBenefitIdMap.searchBenefitByKeyword(name);
            }
            Log.record("会员权益🔎按名称查询[" + name + "]#权益库共"
                    + MemberBenefitIdMap.getMap().size() + "件"
                    + (benefitId == null ? "#未匹配到权益 ID" : "#匹配[" + benefitId + "]"));
        } catch (Throwable t) {
            Log.err(TAG, "searchBenefitByName err:", t);
        }
    }

    /** 「立即兑换」：按 benefitId 立刻走一次兑换（不受整点/每日开关影响）。 */
    public static void grabNow(String benefitId) {
        try {
            if (benefitId == null || benefitId.isEmpty()) {
                return;
            }
            String name = MemberBenefitIdMap.getRealName(benefitId);
            if (name == null || name.isEmpty()) {
                name = benefitId;
            }
            MemberExchangeStatusStore.record(benefitId, name,
                    MemberExchangeStatusStore.STATE_QUEUED, "正在提交兑换", "");
            // 余额基线优先读账本缓存：原来为拿这个基线单独发一次 queryPointBalance，
            // 一次点击变成「前置余额 + 兑换 + 回查余额」3 次 RPC 且吃 exchange.balance 预算。
            // 缓存缺失时交给 verifyGrant 在回执成功需要核实时按需补查，不阻断主请求。
            int pointBalance = MemberPointLedger.cachedBalance(UserIdMap.getCurrentUid());
            // 标记为手动来源：兑换动作记在 exchange.manual 分类上，不被后台任务的预算挤掉
            MANUAL_ROUND.set(Boolean.TRUE);
            int consumed;
            try {
                consumed = exchangeSingleTarget(name, pointBalance, 100);
            } finally {
                MANUAL_ROUND.remove();
            }
            if (consumed <= 0) {
                Log.record("会员兑换⚡[" + name + "]立即兑换未成功#详见会员日志");
            }
            MemberExchangeStatusStore.flush();
        } catch (Throwable t) {
            Log.err(TAG, "grabNow err:", t);
        }
    }

    /* ==================== 整点秒杀 ==================== */

    /** 秒杀候选：预热阶段就把兑换需要的字段全部备好，到点只发一次 exchangeMemberBenefit。 */
    private static final class SecKillCandidate {
        final String benefitId;
        final String name;
        final String itemId;
        final String strategyType;
        final int point;
        final String yuan;
        /**
         * 商品参与的场次（用户勾选优先，其次服务端开抢整点）；空数组表示场次未知。
         * 一个商品可以同时勾 10 点和 20 点，因此这里是集合而不是单一整点。
         */
        final int[] hours;

        SecKillCandidate(String benefitId, String name, String itemId, String strategyType,
                         int point, String yuan, int[] hours) {
            this.benefitId = benefitId;
            this.name = name;
            this.itemId = itemId;
            this.strategyType = strategyType;
            this.point = point;
            this.yuan = yuan;
            this.hours = hours == null ? new int[0] : hours;
        }

        /**
         * 是否属于本次整点：只抢与当前整点一致的场次。
         * <p>开抢整点未知（服务端没给、用户也没勾）时不能当成「每个整点都能抢」：
         * 10 点上架的商品会被 20 点的枪打中，服务端回成功却没有订单，白白占掉当天名额。
         * 这类商品留给用户在权益列表点「立即兑换」，不进入自动枪。
         */
        boolean belongsTo(int hour) {
            for (int h : hours) {
                if (h == hour) {
                    return true;
                }
            }
            return false;
        }

        /** 换成指定场次的副本：场次未知的商品兜底到用户配置的整点时用。 */
        SecKillCandidate atHour(int targetHour) {
            return new SecKillCandidate(benefitId, name, itemId, strategyType, point, yuan,
                    new int[]{targetHour});
        }

        /** 混合支付（需现金）商品：整点连打阶段跳过，放到窗口末次再试。 */
        boolean mixedPay() {
            return "POINT_CASH_PAY".equalsIgnoreCase(strategyType) || isPositiveAmount(yuan);
        }
    }

    /** 场次列表转数组：候选到点判断只需要遍历，不保留包装类型。 */
    private static int[] hourArray(java.util.List<Integer> hours) {
        int size = hours == null ? 0 : hours.size();
        int[] arr = new int[size];
        for (int i = 0; i < size; i++) {
            arr[i] = hours.get(i);
        }
        return arr;
    }

    /**
     * 重载/切号后补排整点秒杀。
     *
     * <p>{@code ModelTask.stopTask()} 会清空模型下的全部子任务，而切号/重载一定会走这一步：
     * 排好的整点秒杀连同预热、校时、连打一起被清掉，之后没人重建，
     * 到了整点日志里一条会员记录都没有（表现就是「一点动静也没有」）。
     * 初始化完成后再排一次，让闹钟链在任何一次重载后都能自愈。
     */
    public static void rearmSecKill() {
        try {
            AntMember member = Model.getModel(AntMember.class);
            if (member == null) {
                return;
            }
            boolean enabled = !Boolean.FALSE.equals(member.getMemberPointExchangeSecKill().getValue());
            String times = secKillTimesFor(member);
            if (!enabled || times.isEmpty()) {
                return;
            }
            scheduleSecKill(member, times, true);
        } catch (Throwable t) {
            Log.err(TAG, "rearmSecKill err:", t);
        }
    }

    /**
     * 调度最近一个整点秒杀任务：先排预热（整点前 15 秒），再排到点毫秒级连打与窗口补抢。
     *
     * @param model   所属 Model（用于 addChildTask）
     * @param times   秒杀时间点，逗号分隔，支持 "HH:mm" 与 "HH:mm:ss"
     * @param enabled 开关
     */
    public static void scheduleSecKill(ModelTask model, String times, boolean enabled) {
        try {
            if (!enabled || model == null || times == null) {
                return;
            }
            /*
             * 一件商品都没勾选时，整点必然空打：预热要占 110 秒唤醒锁、库存刷新要连刷 21 次、
             * 连打加补抢还要发 16 次兑换请求。这些开销换不来任何结果，只白耗电与通道，
             * 所以排程阶段直接跳过。用户勾选后，配置保存重载会重新走到这里排上。
             */
            if (!hasConfiguredBenefits(Model.getModel(AntMember.class))) {
                Log.i(TAG, "未勾选权益商品，跳过整点秒杀排程（省电）");
                return;
            }
            // 静默只影响整点开抢，闹钟照常排：解除静默后无需重新排程
            long now = System.currentTimeMillis();
            long best = -1;
            String bestText = "";
            String[] parts = times.split("[,，;；]");
            for (String p : parts) {
                String t = p.trim();
                if (t.isEmpty()) {
                    continue;
                }
                long millis = nextMillisOfTime(t);
                if (millis > 0 && (best == -1 || millis < best)) {
                    best = millis;
                    bestText = t;
                }
            }
            if (best <= 0) {
                Log.i(TAG, "秒杀时间配置无效，未调度");
                return;
            }
            Calendar targetTime = Calendar.getInstance();
            targetTime.setTimeInMillis(best);
            // best 在上面的解析循环里被反复赋值，lambda 里必须用不可变的副本
            final long targetMillis = best;
            final int targetHour = targetTime.get(Calendar.HOUR_OF_DAY);
            int scheduledAttempts = 0;

            long prewarmTime = targetMillis - SEC_KILL_PREWARM_MS;
            if (prewarmTime > now && model.addChildTask(new ModelTask.ChildModelTask(
                    "AntMemberSecKillWarm_" + targetMillis, "antMember",
                    () -> prewarmSecKill(targetHour, targetMillis), prewarmTime))) {
                scheduledAttempts++;
            }
            for (long offset : SEC_KILL_BURST_OFFSETS_MS) {
                if (scheduleSecKillAttempt(model, targetHour, targetMillis, offset, now)) {
                    scheduledAttempts++;
                }
            }
            for (long offset : SEC_KILL_LATE_OFFSETS_MS) {
                if (scheduleSecKillAttempt(model, targetHour, targetMillis, offset, now)) {
                    scheduledAttempts++;
                }
            }
            /*
             * 兜底补枪：进程在整点后才被杀掉重启（或模块晚启动）时，上面的连打时间点都已过去，
             * 原来会一直空等到 30s 补抢，等于整点白等。窗口内就直接现在打一枪。
             */
            long lateBy = now - targetMillis;
            if (lateBy > 0 && lateBy < SEC_KILL_RETRY_WINDOW_MS
                    && model.addChildTask(new ModelTask.ChildModelTask(
                    "AntMemberSecKill_" + targetMillis + "_resume", "antMember",
                    () -> executeSecKill(targetHour, lateBy, System.currentTimeMillis()), 0L))) {
                scheduledAttempts++;
                Log.i(TAG, "秒杀已过整点 " + (lateBy / 1000) + "s，立即补一枪");
            }
            if (scheduledAttempts > 0) {
                Log.i(TAG, "已调度整点秒杀 " + bestText + "（" + Math.max(0, targetMillis - now) / 1000
                        + "s 后，预热1次+连打" + SEC_KILL_BURST_OFFSETS_MS.length
                        + "次+补抢" + SEC_KILL_LATE_OFFSETS_MS.length + "次）");
            }
            // 区间库存刷新：整点前 before 秒就开始按间隔轮询，别拿预热那一刻的旧快照空打
            long[] stockWindow = stockWindow();
            long stockStart = targetMillis - stockWindow[0];
            if (stockStart > now && model.addChildTask(new ModelTask.ChildModelTask(
                    "AntMemberSecKillStock_" + targetMillis, "antMember",
                    () -> refreshStockWindow(targetMillis), stockStart))) {
                Log.i(TAG, "已调度库存刷新：整点前" + stockWindow[0] / 1000 + "s 起每"
                        + stockWindow[2] / 1000 + "s 一次");
            }
            /*
             * 整点前 60 秒单独校一次时：校时原本挂在预热里，进程晚起/预热没排上时会整轮「未校时」，
             * 手机时间偏 1 秒就等于整点打空。单独排一次不受预热是否跑到影响。
             */
            long clockTime = targetMillis - 60_000L;
            if (clockTime > now && (!serverOffsetKnown
                    || ServerClockSync.expired(serverOffsetSyncedAt, now))
                    && model.addChildTask(new ModelTask.ChildModelTask(
                    "AntMemberSecKillClock_" + targetMillis, "antMember",
                    AntMemberExchange::calibrateServerClock, clockTime))) {
                Log.i(TAG, "已调度整点校时：整点前 60s");
            }
            /*
             * 整点前 2 秒：用一次轻量查询把 RPC 通道焐热，并按最新权益库重建候选。
             * 首枪若打在冷连接上，光建连就要几百毫秒，等于把最贵的几毫秒送给了别人。
             */
            long hotTime = targetMillis - 2_000L;
            if (hotTime > now && model.addChildTask(new ModelTask.ChildModelTask(
                    "AntMemberSecKillHot_" + targetMillis, "antMember",
                    () -> warmSecKillChannel(targetHour), hotTime))) {
                Log.i(TAG, "已调度整点前 2s 通道预热");
            }
        } catch (Throwable t) {
            Log.err(TAG, "scheduleSecKill err:", t);
        }
    }

    /** 排一次秒杀尝试；已错过的时间点直接跳过（进程晚启动时不补发）。 */
    private static boolean scheduleSecKillAttempt(ModelTask model, int targetHour, long best,
                                                  long offset, long now) {
        long execTime = best + offset;
        if (execTime < now) {
            return false;
        }
        String taskId = "AntMemberSecKill_" + best + "_" + offset;
        return model.addChildTask(new ModelTask.ChildModelTask(taskId, "antMember",
                () -> executeSecKill(targetHour, offset, execTime), execTime));
    }

    /**
     * 整点前 2 秒的收尾准备：发一次最轻的会员查询焐热通道，再用最新权益库重建候选。
     * <p>预热阶段（整点前 15 秒）之后库存可能又变过，这里不重新拉详情（来不及），
     * 只重建内存候选，保证首枪用的是当前勾选顺序。
     */
    private static void warmSecKillChannel(int targetHour) {
        try {
            GATE.beginRound();
            final long[] probeCost = {0L};
            rpc(MemberActionBudget.CAT_EXCHANGE_BROWSE, "warmProbe", 4, () -> {
                long t0 = System.currentTimeMillis();
                try {
                    return AntMemberRpcCall.queryPointCert(1, 1);
                } finally {
                    probeCost[0] = System.currentTimeMillis() - t0;
                }
            });
            buildSecKillCandidates(targetHour, false);
            Log.i(TAG, "通道预热完成 rtt=" + probeCost[0] + "ms 候选" + secKillCandidates.size() + "件");
        } catch (Throwable t) {
            Log.err(TAG, "warmSecKillChannel err:", t);
        }
    }

    /**
     * 整点前预热：拉库、把候选项的 itemId/strategyType 补齐、读一次积分余额。
     * 这些请求放在整点前，整点那一刻就只剩一次兑换 RPC。
     */
    private static void prewarmSecKill(int targetHour, long targetMillis) {
        try {
            /*
             * 没勾选任何商品时先收手：让路窗口、110 秒唤醒锁、库存刷新都换不来一次可兑换的请求。
             * 排程阶段已经挡过一次，这里再挡是因为勾选可能在排程之后被清空。
             */
            if (!hasConfiguredBenefits(Model.getModel(AntMember.class))) {
                Log.i(TAG, "秒杀预热跳过：未勾选权益商品（不占唤醒锁、不让路）");
                return;
            }
            // 整点前 15 秒就开始让路，到整点后 90 秒结束：其他模块这一轮直接不跑
            SecKillBurst.begin(SEC_KILL_PREWARM_MS + 95_000L);
            // 锁屏防深睡：从预热点火到整点后 90 秒保持 CPU 清醒，到时自动释放
            TaskWakeLock.hold("seckill", targetMillis + 95_000L - System.currentTimeMillis());
            GATE.beginRound();
            beginSecKillRound(targetHour);
            calibrateServerClock();
            if (MemberBenefitIdMap.getMap().isEmpty() || MemberBenefitIdMap.getDetailMap().isEmpty()) {
                Log.i(TAG, "秒杀预热：权益库为空，现场补拉");
                fetchDynamicBenefits();
            }
            buildSecKillCandidates(targetHour, true);
            secKillPointBalance = queryPointBalance();
            // 进程晚起或刷新任务没排上时，预热这一步兜一次，区间内照样会自动刷新
            refreshStockWindow(targetMillis);
            Log.other("会员积分秒杀[" + targetHour + "点]预热完成#候选" + secKillCandidates.size()
                    + "个#可用积分" + (secKillPointBalance < 0 ? "未知" : secKillPointBalance)
                    + "#时钟偏差" + (serverOffsetKnown ? serverOffsetMs + "ms" : "未知"));
            // 预热任务可能因进程重建晚到：仍然对齐到整点前 1 秒再确认一次候选
            Log.i(TAG, "距整点 " + Math.max(0, targetMillis - System.currentTimeMillis()) + "ms");
        } catch (Throwable t) {
            Log.err(TAG, "prewarmSecKill err:", t);
        }
    }

    /**
     * 区间库存刷新：整点前 before 秒到整点后 after 秒之间，每隔 interval 秒重新拉一次本轮候选的详情。
     *
     * <p>整点放货后商品的积分/开抢时间/上下架都可能变，只在整点前拉一次库等于拿旧快照空打，
     * 表现就是「明明有货却一直抢不到」。刷新独立成一个线程，与兑换尝试互不干扰。
     */
    private static void refreshStockWindow(long targetMillis) {
        if (stockRefreshRunning && stockRefreshTarget == targetMillis) {
            return;
        }
        if (!hasConfiguredBenefits(Model.getModel(AntMember.class))) {
            // 没有勾选商品时每 10 秒空刷一次纯属耗电，整段窗口直接不启动
            Log.i(TAG, "库存刷新跳过：未勾选权益商品");
            return;
        }
        long[] window = stockWindow();
        final long before = window[0];
        final long after = window[1];
        final long interval = window[2];
        stockRefreshTarget = targetMillis;
        stockRefreshRunning = true;
        final TodayLedger.Entry ledgerEntry = TodayLedger.current();
        Thread thread = new Thread(() -> {
            try (TodayLedger.Scope ignored = TodayLedger.bind(ledgerEntry)) {
                long startAt = targetMillis - before;
                long endAt = targetMillis + after;
                long wait = startAt - System.currentTimeMillis();
                if (wait > 0) {
                    Thread.sleep(wait);
                }
                Calendar cal = Calendar.getInstance();
                cal.setTimeInMillis(targetMillis);
                int hour = cal.get(Calendar.HOUR_OF_DAY);
                int round = 0;
                while (System.currentTimeMillis() <= endAt) {
                    round++;
                    if (round == 1 && (MemberBenefitIdMap.getMap().isEmpty()
                            || MemberBenefitIdMap.getDetailMap().isEmpty())) {
                        Log.i(TAG, "库存刷新：权益库为空，先全量拉一次");
                        fetchDynamicBenefits();
                    }
                    int cached = secKillCandidates.size();
                    int refreshed = refreshStockForHour(hour);
                    // 一件都没刷新到（自动名单为空）时每轮都打会把日志刷满，这里抽稀
                    if (refreshed > 0 || round == 1 || round % 6 == 0) {
                        Log.i(TAG, "库存刷新#" + round + " 详情" + refreshed + "件 候选"
                                + cached + "→" + secKillCandidates.size());
                    }
                    long left = endAt - System.currentTimeMillis();
                    if (left <= 0) {
                        break;
                    }
                    Thread.sleep(Math.min(interval, left));
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (Throwable t) {
                Log.err(TAG, "库存刷新线程异常", t);
            } finally {
                stockRefreshRunning = false;
            }
        }, "Sesame-SecKillStock");
        thread.setDaemon(true);
        thread.start();
        Log.i(TAG, "库存刷新已启动：整点前" + before / 1000 + "s ~ 后" + after / 1000
                + "s，每" + interval / 1000 + "s 一次");
    }

    /**
     * 刷一轮本小时候选商品的详情，随后重建候选。
     * <p>库存/积分/开抢时间一律以服务端最新返回为准；只刷命中本整点的商品，避免无谓请求。
     *
     * @return 成功刷到详情的件数
     */
    private static int refreshStockForHour(int hour) {
        int done = 0;
        try {
            STOCK_GATE.beginRound();
            List<String> ids = new ArrayList<>();
            for (SecKillCandidate candidate : secKillCandidates) {
                if (candidate.belongsTo(hour) && !ids.contains(candidate.benefitId)) {
                    ids.add(candidate.benefitId);
                }
            }
            if (ids.isEmpty()) {
                // 候选没建起来（还没预热）时按权益列表的勾选顺序刷，否则每轮都是「详情0件 候选0→0」空转
                AntMember member = Model.getModel(AntMember.class);
                Set<String> selected = member == null
                        ? null : member.getMemberPointExchangeBenefitList().getValue();
                if (selected != null) {
                    for (String benefitId : selected) {
                        if (benefitId != null && !benefitId.trim().isEmpty() && !ids.contains(benefitId.trim())) {
                            ids.add(benefitId.trim());
                        }
                    }
                }
            }
            if (ids.isEmpty()) {
                // 再兜一层：权益库里的场次（用户勾选优先，其次服务端开抢整点）
                for (String benefitId : MemberBenefitIdMap.getMap().keySet()) {
                    int[] hours = hourArray(MemberGrabRules.candidateHours(
                            MemberBenefitIdMap.getChosenHours(benefitId),
                            MemberBenefitIdMap.getGrabHour(benefitId)));
                    for (int h : hours) {
                        if (h == hour && !ids.contains(benefitId)) {
                            ids.add(benefitId);
                            break;
                        }
                    }
                }
            }
            for (String benefitId : ids) {
                if (STOCK_GATE.isStopped()) {
                    break;
                }
                try {
                    String raw = stockRpc("detail:" + benefitId, 2,
                            () -> AntMemberRpcCall.querySingleBenefitDetail(benefitId));
                    if (raw != null && !raw.isEmpty()) {
                        parseAndAddBenefit(raw);
                        done++;
                    }
                } catch (Throwable t) {
                    Log.i(TAG, "刷新[" + benefitId + "]详情失败：" + t);
                }
            }
            if (done > 0) {
                buildSecKillCandidates(hour, false);
                MemberBenefitIdMap.save(UserIdMap.getCurrentUid());
            }
        } catch (Throwable t) {
            Log.err(TAG, "refreshStockForHour err:", t);
        }
        return done;
    }

    /** 读「库存刷新区间」：支持 前秒,后秒,间隔秒 / 只填间隔 / 留空，统一由配置规则解析。 */
    private static long[] stockWindow() {
        String raw = null;
        try {
            AntMember member = Model.getModel(AntMember.class);
            raw = member == null ? null : member.getMemberPointExchangeStockRefresh().getValue();
        } catch (Throwable ignored) {
            // 配置未加载时用默认区间
        }
        int[] window = MemberSecKillTimes.stockWindow(raw);
        return new long[]{window[0] * 1000L, window[1] * 1000L, window[2] * 1000L};
    }

    /**
     * 用户是否勾选过任何权益商品（「权益列表」或「额外兑换」）。
     * <p>两边都为空时，秒杀无论在预热还是整点那一刻都不可能产生兑换请求，
     * 排程与库存刷新都可以整体跳过，避免整点白占唤醒锁和通道。
     * <p>模型尚未加载时返回 true（按「可能有商品」处理）：宁可多排一次，
     * 也不能在早期初始化阶段把用户的秒杀排程误判掉。
     */
    private static boolean hasConfiguredBenefits(AntMember member) {
        if (member == null) {
            return true;
        }
        try {
            Set<String> selected = member.getMemberPointExchangeBenefitList().getValue();
            if (hasNonBlank(selected)) {
                return true;
            }
            return hasNonBlank(member.getMemberPointExchangeExtraList().getValue());
        } catch (Throwable t) {
            return true;
        }
    }

    private static boolean hasNonBlank(Set<String> values) {
        if (values == null) {
            return false;
        }
        for (String value : values) {
            if (value != null && !value.trim().isEmpty()) {
                return true;
            }
        }
        return false;
    }

    /**
     * 当前配置的实际秒杀时间点：10 点 / 20 点开关 + 自定义时间点合并后的结果。
     * 调度、校时、唤醒闹钟都走这一个口径。
     */
    public static String secKillTimesFor(AntMember member) {
        if (member == null) {
            return "";
        }
        boolean ten = !Boolean.FALSE.equals(member.getMemberSecKillAtTen().getValue());
        boolean twenty = !Boolean.FALSE.equals(member.getMemberSecKillAtTwenty().getValue());
        return MemberSecKillTimes.resolve(ten, twenty,
                member.getMemberPointExchangeSecKillTimes().getValue());
    }

    /** 秒杀执行体：按校准后的服务端时刻自旋对齐，再执行本轮尝试。 */
    private static void executeSecKill(int targetHour, long offset, long execTime) {
        try {
            // 勾选在排程后被清空：剩余连打不必再让路、也不必再发请求（finally 仍会归还锁并排下一轮）
            if (!hasConfiguredBenefits(Model.getModel(AntMember.class))) {
                if (offset == 0) {
                    Log.i(TAG, "秒杀尝试跳过：未勾选权益商品");
                }
                return;
            }
            // 预热任务可能没赶上（进程刚起），这里再兜一次让路窗口
            SecKillBurst.begin(95_000L);
            // 校准到服务端时间：本机快/慢多少就整体挪多少
            // 校准到服务端时间：本机快/慢多少就整体挪多少；校时结果过期则按本机时间打
            long fireLocal = ServerClockSync.localFireMillis(execTime, serverOffsetMs,
                    serverOffsetKnown, serverOffsetSyncedAt);
            spinUntil(fireLocal);
            long delta = System.currentTimeMillis() - fireLocal;
            Log.i(TAG, "秒杀触达+" + offset + "ms#实际偏差" + delta + "ms"
                    + (serverOffsetKnown ? "#已校时" + serverOffsetMs + "ms" : "#未校时"));
            // 今日台账留一行最后一次触发的计划/实际偏差，真机不用翻日志也能看到精度
            TodayLedger.snapshot("秒杀触发偏差", "第+" + offset + "ms枪#实际" + delta + "ms"
                    + (serverOffsetKnown ? "#已校时" : "#未校时"));
            doBurstExchange(targetHour, offset);
        } catch (Throwable t) {
            Log.err(TAG, "executeSecKill err:", t);
        } finally {
            // 仅窗口末次尝试滚动到下一轮，避免同一整点的多次尝试各排一遍下一轮
            if (offset >= SEC_KILL_RETRY_WINDOW_MS) {
                // 窗口结束，提前归还唤醒锁（不归还也会按时长自动释放）
                TaskWakeLock.release();
                rescheduleSecKill();
            }
        }
    }

    /** 最后几十毫秒用自旋对齐，避免 Thread.sleep 的毫秒抖动错过库存。 */
    private static void spinUntil(long targetMillis) {
        long remain = targetMillis - System.currentTimeMillis();
        if (remain <= 0) {
            return;
        }
        /*
         * 任务有可能早到（调度粒度、进程被唤醒的时刻都可能偏早几百毫秒）。
         * 原实现只在「剩余 ≤50ms」时才自旋，早到时会直接发请求，等于在整点前就白白打掉首枪。
         * 这里先把大段时间睡掉，最后 20ms 再自旋，保证请求尽量落在整点之后。
         */
        if (remain > 25) {
            try {
                Thread.sleep(remain - 20);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        while (System.currentTimeMillis() < targetMillis) {
            Thread.yield();
        }
    }

    /**
     * 用一次轻量 RPC 的 serverTime 校准本机时钟（按往返中点算，误差约 RTT/2）。
     * <p>服务端按它自己的整点放库存，手机时间偏 1 秒就整轮落空，所以这一步比多打几次更重要。
     */
    private static void calibrateServerClock() {
        try {
            // 单点采样赶上网络抖动时，RTT/2 的误差就直接让整点打空；
            // 采三次、丢弃异常值、按 RTT 取前几个的中位数，稳定得多
            java.util.List<ServerClockSync.Sample> samples = new java.util.ArrayList<>(3);
            for (int i = 0; i < 3; i++) {
                long t0 = System.currentTimeMillis();
                String raw = rpc(MemberActionBudget.CAT_EXCHANGE_BALANCE, "calibrate", 30,
                        AntMemberRpcCall::queryMemberInfo);
                long t1 = System.currentTimeMillis();
                if (raw == null || raw.isEmpty()) {
                    continue;
                }
                Long server = null;
                try {
                    JSONObject jo = parse(raw);
                    server = optServerTime(jo);
                    if (server == null && jo != null) {
                        server = optServerTime(jo.optJSONObject("data"));
                    }
                } catch (Throwable ignored) {
                    // 非 JSON（风控页等）时放弃这一次采样
                }
                if (server == null || server <= 0) {
                    continue;
                }
                samples.add(new ServerClockSync.Sample(t0, server, t1));
            }
            long offset = ServerClockSync.medianOffset(samples);
            if (offset == Long.MIN_VALUE) {
                return;
            }
            serverOffsetMs = offset;
            serverOffsetKnown = true;
            serverOffsetSyncedAt = System.currentTimeMillis();
            saveSecKillState();
            Log.i(TAG, "时钟校准 offset=" + offset + "ms 样本=" + samples.size());
        } catch (Throwable t) {
            Log.err(TAG, "calibrateServerClock err:", t);
        }
    }

    /** 兼容 serverTime / currentTime / currentTimeMills（秒或毫秒；支付宝把 Mills 拼成了这样）。 */
    private static Long optServerTime(JSONObject jo) {
        if (jo == null) {
            return null;
        }
        long v = jo.optLong("serverTime", 0L);
        if (v <= 0) {
            v = jo.optLong("currentTime", 0L);
        }
        if (v <= 0) {
            // 真实响应里用的是 currentTimeMills（多了一个 s），只认 currentTime 会一直「未校时」
            v = jo.optLong("currentTimeMills", 0L);
        }
        if (v <= 0) {
            v = jo.optLong("currentTimeMillis", 0L);
        }
        if (v <= 0) {
            v = jo.optLong("timestamp", 0L);
        }
        if (v <= 0) {
            return null;
        }
        return v < 100_000_000_000L ? v * 1000L : v;
    }

    /** 当前整点执行完后，重排下一个秒杀时间点（支持多时间点如 10:00:00,20:00:00）。 */
    private static void rescheduleSecKill() {
        try {
            AntMember member = Model.getModel(AntMember.class);
            if (member == null) {
                return;
            }
            String times = secKillTimesFor(member);
            boolean enabled = member.getMemberPointExchangeSecKill().getValue();
            scheduleSecKill(member, times, enabled);
        } catch (Throwable t) {
            Log.err(TAG, "rescheduleSecKill err:", t);
        }
    }

    /**
     * 构建候选：勾选顺序优先，其次旧版自动名单与按名称兑换，最后是开抢整点命中的商品。
     * prewarm=true 时允许现场搜索/补详情（整点前有时间），到点阶段只读缓存。
     */
    private static void buildSecKillCandidates(int hour, boolean prewarm) {
        secKillCandidates.clear();
        secKillCacheHour = hour;
        secKillEmptyLogged = false;
        Set<String> benefitIds = new LinkedHashSet<>();
        // 配置页刚选好的 10/20 点写在另一个进程里：取候选前重新读一次，避免按旧场次打空
        MemberBenefitIdMap.reloadChosenHours(UserIdMap.getCurrentUid());

        AntMember member = Model.getModel(AntMember.class);
        if (member != null) {
            /*
             * 配置页「会员积分 | 权益列表」的勾选顺序就是抢购顺序：
             * 先勾的排前面，首枪并发也按这个顺序发，不再被「混合支付排后面」打乱。
             */
            Set<String> selected = member.getMemberPointExchangeBenefitList().getValue();
            if (selected != null) {
                for (String benefitId : selected) {
                    if (benefitId != null && !benefitId.trim().isEmpty()) {
                        benefitIds.add(benefitId.trim());
                    }
                }
            }
            // 「额外兑换商品」补在勾选之后：用来兜住权益列表里没出现的商品
            Set<String> extra = member.getMemberPointExchangeExtraList().getValue();
            if (extra != null) {
                for (String benefitId : extra) {
                    if (benefitId != null && !benefitId.trim().isEmpty()) {
                        benefitIds.add(benefitId.trim());
                    }
                }
            }
        }
        // 议题 #25：候选只来自「权益列表」与「额外兑换」两个勾选集合。
        // 原实现在这之后还会遍历整个权益库，把同场次（grabHour 命中整点）的商品无条件加入候选，
        // 结果是不勾选也会被自动兑换；两个列表都为空时更会变成整库乱抢。
        if (benefitIds.isEmpty()) {
            return;
        }

        // 场次未知的商品先单独放着：一个已知候选都没有时才按配置整点兜底
        java.util.List<SecKillCandidate> unknownHourItems = new java.util.ArrayList<>();
        for (String benefitId : benefitIds) {
            if (!Status.canMemberPointExchangeBenefitToday(benefitId)) {
                continue;
            }
            String name = MemberBenefitIdMap.getRealName(benefitId);
            if (name == null || name.isEmpty()) {
                name = benefitId;
            }
            String itemId = MemberBenefitIdMap.getItemId(benefitId);
            if (prewarm && itemId.isEmpty()) {
                // 详情缺失：整点前补一次，避免到点还要多花一个 RPC
                parseAndAddBenefit(rpc(MemberActionBudget.CAT_EXCHANGE_DETAIL,
                        "detail:" + benefitId, 4,
                        () -> AntMemberRpcCall.querySingleBenefitDetail(benefitId)));
                itemId = MemberBenefitIdMap.getItemId(benefitId);
            }
            if (itemId.isEmpty()) {
                Log.i(TAG, "[" + name + "] 没有 itemId，无法兑换，不参与秒杀");
                continue;
            }
            String yuan = MemberBenefitIdMap.getYuan(benefitId);
            // 兑换方式按策略推断，缺策略不再拦：服务端已不稳定返回 strategyType
            String strategyType = MemberGrabRules.exchangeType(
                    MemberBenefitIdMap.getStrategyType(benefitId), yuan);
            // 场次以用户在权益页勾选的 10/20 点为准，没选过才用服务端开抢整点
            int[] hours = hourArray(MemberGrabRules.candidateHours(
                    MemberBenefitIdMap.getChosenHours(benefitId), MemberBenefitIdMap.getGrabHour(benefitId)));
            SecKillCandidate candidate = new SecKillCandidate(benefitId, name, itemId, strategyType,
                    parsePositive(MemberBenefitIdMap.getPoint(benefitId)), yuan, hours);
            if (hours.length == 0) {
                unknownHourItems.add(candidate);
            } else {
                secKillCandidates.add(candidate);
            }
        }
        if (secKillCandidates.isEmpty() && !unknownHourItems.isEmpty()) {
            int lastHour = lastSecKillHour();
            if (lastHour > 0 && hour < lastHour) {
                // 场次未知的商品只在配置的最后一个整点兜底。
                // 用户勾的是 20 点的商品，10 点的整点不该替它出手——否则会在错误场次强行兑换，
                // 连续调起收银台并反复报「这颗能量球太抢手」。
                Log.record("会员积分秒杀[" + hour + "点]#" + unknownHourItems.size()
                        + "件商品未取到开抢整点，留到最后一个整点(" + lastHour + "点)兜底，本整点静默");
            } else {
                // 兜底：已知场次一件都没有，就把场次未知的商品挂到当前配置的整点，
                // 否则「勾了但永远不抢」——服务端不再返回 grabHour 时这是唯一能打出去的路
                for (SecKillCandidate c : unknownHourItems) {
                    secKillCandidates.add(c.atHour(hour));
                }
                Log.record("会员积分秒杀[" + hour + "点]#" + unknownHourItems.size()
                        + "件商品未取到开抢整点，按最后一个整点兜底");
            }
        }
        // 候选列表写一条明细：用户能直接对照配置页的勾选顺序，确认到点会按什么顺序抢
        if (!secKillCandidates.isEmpty()) {
            StringBuilder plan = new StringBuilder("会员积分秒杀[" + hour + "点]候选顺序：");
            for (int i = 0; i < secKillCandidates.size(); i++) {
                SecKillCandidate c = secKillCandidates.get(i);
                plan.append(i == 0 ? "" : " → ")
                        .append(i + 1).append('.').append(c.name)
                        .append('(').append(c.point).append("积分")
                        .append(c.mixedPay() ? "+现金" : "")
                        .append(')');
            }
            Log.record(plan.toString());
        }
        if (!unknownHourItems.isEmpty() && !secKillCandidates.isEmpty()) {
            Log.record("会员积分秒杀[" + hour + "点]#" + unknownHourItems.size()
                    + "件场次未知的商品本整点不打（有确定场次的候选优先）");
        }
    }

    /**
     * 一轮秒杀尝试：对候选逐个直接发兑换。
     *
     * @param offsetMs 距整点的偏移，用于区分连打/末次（混合支付只在末次尝试）
     */
    private static void doBurstExchange(int hour, long offsetMs) {
        try {
            boolean finalPass = offsetMs >= SEC_KILL_RETRY_WINDOW_MS;
            beginSecKillRound(hour);
            ensureSecKillStateLoaded();
            ensureDeadHour(hour);
            if (secKillCacheHour != hour || secKillCandidates.isEmpty()) {
                buildSecKillCandidates(hour, false);
            }
            if (secKillCandidates.isEmpty()) {
                if (!secKillEmptyLogged) {
                    secKillEmptyLogged = true;
                    AntMember member = Model.getModel(AntMember.class);
                    Set<String> selected = member == null
                            ? null : member.getMemberPointExchangeBenefitList().getValue();
                    boolean noSelection = selected == null || selected.isEmpty();
                    Log.record("会员积分秒杀[" + hour + "点]#没有可抢商品"
                            + (noSelection
                            ? "（配置-会员-「会员积分 | 权益列表」还没勾选商品，先进权益列表刷新并勾选）"
                            : "（已勾选商品缺少 itemId/详情，进权益列表点一次「刷新权益库」）"));
                }
                return;
            }
            if (secKillPointBalance < 0) {
                secKillPointBalance = queryPointBalance(false);
            }
            if (secKillPointBalance < 0 && !finalPass) {
                // 积分未知但仍在连打阶段：不阻塞，先按候选里的积分下限尝试
                Log.i(TAG, "秒杀积分余额未知，按候选价格直接尝试");
            }
            long startedAt = System.currentTimeMillis();
            int done = 0;
            int skipped = 0;
            java.util.Map<String, Integer> codes = new java.util.HashMap<>();
            java.util.List<SecKillCandidate> todo = new java.util.ArrayList<>();
            for (SecKillCandidate candidate : secKillCandidates) {
                if (!Status.canMemberPointExchangeBenefitToday(candidate.benefitId)) {
                    continue;
                }
                if (!candidate.belongsTo(hour)) {
                    continue;
                }
                // 已确认无货/下架/超限购的商品，本整点剩余补枪不再浪费通道
                if (secKillDeadIds.contains(candidate.benefitId)) {
                    skipped++;
                    continue;
                }
                if (candidate.point > 0 && secKillPointBalance > 0 && candidate.point > secKillPointBalance) {
                    skipped++;
                    continue;
                }
                todo.add(candidate);
            }
            java.util.Set<String> attempted = new java.util.HashSet<>();
            if (offsetMs == 0 && todo.size() > 1 && !SECKILL_GATE.isStopped()) {
                // 首枪并发：勾选靠前的几件同时发，省掉串行排队的那几百毫秒
                done = firstShotParallel(hour, todo, codes, attempted);
            }
            for (SecKillCandidate candidate : todo) {
                if (secKillRiskHour == hour || SECKILL_GATE.isStopped()) {
                    break;
                }
                // 已经抢到并进入设备级静默，本整点不再继续占用通道
                if (attempted.contains(candidate.benefitId)) {
                    // 首枪已经打过这件，同一枪不再重复占用通道
                    continue;
                }
                if (secKillDeadIds.contains(candidate.benefitId)) {
                    continue;
                }
                if (!Status.canMemberPointExchangeBenefitToday(candidate.benefitId)) {
                    continue;
                }
                int consumed = secKillExchange(hour, candidate, codes);
                if (consumed > 0) {
                    secKillPointBalance -= consumed;
                    done++;
                }
            }
            // 每一枪都写清候选/成功/跳过/耗时，失败时能直接看出是没货、余额不够还是通道慢
            Log.i(TAG, "秒杀+" + offsetMs + "ms：候选" + todo.size() + "件，成功" + done
                    + "件，跳过" + skipped + "件，耗时" + (System.currentTimeMillis() - startedAt) + "ms"
                    + (secKillRiskHour == hour ? "（命中风控，本整点停止尝试）"
                    : SECKILL_GATE.isStopped() ? "（闸门熔断：" + SECKILL_GATE.pacerStopReason() + "，本整点剩余尝试跳过）"
                    : ""));
            if (finalPass) {
                int pending = 0;
                for (SecKillCandidate candidate : secKillCandidates) {
                    if (!candidate.belongsTo(hour) || !Status.canMemberPointExchangeBenefitToday(candidate.benefitId)) {
                        continue;
                    }
                    if (!secKillDeadIds.contains(candidate.benefitId)) {
                        pending++;
                    }
                }
                Log.other("会员积分秒杀[" + hour + "点]结束：成功" + done + "件"
                        + "，无货/下架" + secKillDeadIds.size() + "件"
                        + "，仍在售未抢到" + pending + "件"
                        + (codes.isEmpty() ? "" : "#失败原因" + describeCodes(codes)));
                if (!codes.isEmpty()) {
                    TodayLedger.failure("秒杀[" + hour + "点]结束：" + describeCodes(codes));
                }
                // 整点窗口结束，把节流中的最终状态立刻落盘，App 权益页刷新能看到本轮结果
                MemberExchangeStatusStore.flush();
            }
        } catch (Throwable t) {
            Log.err(TAG, "doBurstExchange err:", t);
        }
    }

    /** 换整点时清空「无货」结论，避免把上一轮的失败带到下一轮。 */
    private static void ensureDeadHour(int hour) {
        if (secKillDeadHour != hour) {
            secKillDeadHour = hour;
            secKillDeadIds.clear();
            saveSecKillState();
        }
    }

    /**
     * 读取上次落盘的秒杀状态（每进程一次）。
     * <p>只在两种情况采用：校时结果还在 TTL 内；无货结论属于同一个整点。
     * 跨整点或过期的一律丢弃，宁可从零开始，也不拿旧结论误伤本轮。
     */
    private static void ensureSecKillStateLoaded() {
        if (secKillStateLoaded) {
            return;
        }
        secKillStateLoaded = true;
        try {
            java.io.File file = new java.io.File(
                    io.github.daqinshihuang.sesame.util.FileUtil.MAIN_DIRECTORY_FILE, SEC_KILL_STATE_FILE);
            if (!file.isFile()) {
                return;
            }
            SecKillStateStore.State state = SecKillStateStore.deserialize(
                    io.github.daqinshihuang.sesame.util.FileUtil.readFromFile(file));
            if (state == null) {
                return;
            }
            long now = System.currentTimeMillis();
            if (state.known && !ServerClockSync.expired(state.syncedAt, now)) {
                serverOffsetMs = state.offsetMs;
                serverOffsetKnown = true;
                serverOffsetSyncedAt = state.syncedAt;
            }
            int hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY);
            if (state.hour >= 0 && state.hour == hour && !state.deadIds.isEmpty()) {
                secKillDeadHour = state.hour;
                secKillDeadIds.clear();
                secKillDeadIds.addAll(state.deadIds);
                Log.i(TAG, "恢复本整点无货记录 " + secKillDeadIds.size() + " 件");
            }
        } catch (Throwable t) {
            Log.err(TAG, "ensureSecKillStateLoaded err:", t);
        }
    }

    /** 落盘当前的无货商品与校时结果，供进程被杀后恢复。 */
    private static void saveSecKillState() {
        try {
            SecKillStateStore.State state = new SecKillStateStore.State(secKillDeadHour,
                    serverOffsetMs, serverOffsetKnown, serverOffsetSyncedAt,
                    new java.util.LinkedHashSet<>(secKillDeadIds));
            if (!io.github.daqinshihuang.sesame.ui.settings.WriteResultPolicy.isSaved(
                    io.github.daqinshihuang.sesame.util.FileUtil.write2File(
                            SecKillStateStore.serialize(state),
                            new java.io.File(io.github.daqinshihuang.sesame.util.FileUtil.MAIN_DIRECTORY_FILE,
                                    SEC_KILL_STATE_FILE)))) {
                Log.err(TAG, "保存秒杀状态失败："
                        + io.github.daqinshihuang.sesame.ui.settings.WriteResultPolicy.failedText("秒杀状态"));
            }
        } catch (Throwable t) {
            Log.err(TAG, "saveSecKillState err:", t);
        }
    }

    /** 把结果码汇总成中文原因，日志页一眼能看懂，不用再猜 code。 */
    private static String describeCodes(java.util.Map<String, Integer> codes) {
        StringBuilder sb = new StringBuilder();
        for (java.util.Map.Entry<String, Integer> entry : codes.entrySet()) {
            if (sb.length() > 0) {
                sb.append('；');
            }
            sb.append(codeText(entry.getKey())).append('×').append(entry.getValue());
        }
        return sb.toString();
    }

    /** 常见失败码翻译；未知码原样输出，方便定位新增场景。 */
    private static String codeText(String code) {
        if (code == null || code.isEmpty()) {
            return "未返回结果码";
        }
        switch (code) {
            case "SYSTEM_ERROR":
                return "系统错误";
            case "SYSTEM_BUSY":
                return "系统繁忙";
            case "TIMEOUT":
                return "请求超时";
            case "NETWORK_ERROR":
                return "网络异常";
            case "PROCESS_FAILED":
                return "处理失败";
            case "SOLD_OUT":
            case "STOCK_EMPTY":
            case "BENEFIT_SOLD_OUT":
                return "已抢光";
            case "OFF_SHELF":
            case "BENEFIT_OFF_SHELF":
            case "BENEFIT_NOT_EXIST":
                return "已下架";
            case "LIMIT_EXCEEDED":
                return "超出限购";
            case "POINT_NOT_ENOUGH":
                return "积分不足";
            case "UNKNOWN":
                return "未知结果";
            default:
                return code;
        }
    }

    /** 抢不到且本整点重试无意义的结果：已抢光 / 已下架 / 超出限购 / 积分不足。 */
    private static boolean isTerminalFailure(JSONObject jo, String code) {
        if (code != null) {
            switch (code) {
                case "SOLD_OUT":
                case "STOCK_EMPTY":
                case "BENEFIT_SOLD_OUT":
                case "OFF_SHELF":
                case "BENEFIT_OFF_SHELF":
                case "BENEFIT_NOT_EXIST":
                case "LIMIT_EXCEEDED":
                case "POINT_NOT_ENOUGH":
                    return true;
                default:
                    break;
            }
        }
        if (jo == null) {
            return false;
        }
        String text = jo.optString("desc") + jo.optString("resultDesc") + jo.optString("errorMessage");
        return text.contains("抢光") || text.contains("抢完") || text.contains("兑完")
                || text.contains("下架") || text.contains("库存不足") || text.contains("超出限购");
    }

    /**
     * 首枪并发：把靠前的几件商品同时发出去（线程各自独立 RPC），最多等 2.5 秒。
     * 抢购比的是「谁的请求先到」，串行点 3 件等于自废 600ms。
     */
    private static int firstShotParallel(int hour, java.util.List<SecKillCandidate> todo,
                                         java.util.Map<String, Integer> codes,
                                         java.util.Set<String> attempted) {
        // 首枪只并发「纯积分」商品：混合支付会拉起收银台，同时开多个会把手机刷满跳转
        java.util.List<SecKillCandidate> heads = new java.util.ArrayList<>();
        for (SecKillCandidate candidate : todo) {
            if (!candidate.mixedPay()) {
                heads.add(candidate);
            }
            if (heads.size() >= SEC_KILL_FIRST_SHOT_PARALLEL) {
                break;
            }
        }
        int n = heads.size();
        if (n <= 1) {
            // 只有一件（或全是混合支付）时不值得起线程，串行打即可
            return 0;
        }
        java.util.concurrent.atomic.AtomicInteger ok = new java.util.concurrent.atomic.AtomicInteger();
        java.util.Map<String, Integer> syncCodes = java.util.Collections.synchronizedMap(codes);
        java.util.Set<String> syncAttempted = java.util.Collections.synchronizedSet(attempted);
        // 固定 5 线程的 daemon 池：整点后密集连打时不再反复 new Thread；
        // 语义不变——每件独立 RPC、最多等 2.5 秒、超时后不再等待
        java.util.List<Runnable> tasks = new java.util.ArrayList<>(n);
        final TodayLedger.Entry ledgerEntry = TodayLedger.current();
        StringBuilder names = new StringBuilder();
        for (int i = 0; i < n; i++) {
            final SecKillCandidate candidate = heads.get(i);
            syncAttempted.add(candidate.benefitId);
            names.append(i == 0 ? "" : "、").append(candidate.name);
            tasks.add(() -> {
                try (TodayLedger.Scope ignored = TodayLedger.bind(ledgerEntry)) {
                    int used = secKillExchange(hour, candidate, syncCodes);
                    if (used > 0) {
                        ok.incrementAndGet();
                        secKillPointBalance -= used;
                    }
                }
            });
        }
        SecKillExecutor.runAndWait(tasks, SecKillExecutor.DEFAULT_JOIN_TIMEOUT_MS);
        Log.i(TAG, "首枪并发" + n + "件（" + names + "），成功" + ok.get());
        return ok.get();
    }

    /** 秒杀单品兑换：只用预热好的 itemId/strategyType 直接调兑换接口。
     * 返回消耗积分；0 表示没抢到。
     */
    private static int secKillExchange(int hour, SecKillCandidate candidate,
                                       java.util.Map<String, Integer> codes) {
        long startedAt = System.currentTimeMillis();
        try {
            if (candidate.mixedPay()) {
                // 混合支付：下单成功后立刻拉起官方收银台，用户马上输密码即可锁单
                int consumed = startMixedPayment(candidate.name, candidate.benefitId, candidate.itemId,
                        candidate.point, secKillPointBalance);
                if (consumed > 0) {
                    notifySecKillSuccess(candidate, true);
                }
                return consumed;
            }
            JSONObject jo = secKillRpc(candidate, candidate.strategyType);
            if (jo == null) {
                MemberExchangeStatusStore.record(candidate.benefitId, candidate.name,
                        MemberExchangeStatusStore.STATE_FAILED, "本轮没抢到（请求被限流或空回包）", "");
                return 0;
            }
            if (MemberResultPolicy.isExchangeSuccess(jo)) {
                GrantOutcome granted = verifyGrant(candidate.name, candidate.point, secKillPointBalance, jo, false);
                if (granted != GrantOutcome.GRANTED) {
                    MemberExchangeStatusStore.record(candidate.benefitId, candidate.name,
                            granted == GrantOutcome.UNVERIFIED
                                    ? MemberExchangeStatusStore.STATE_PENDING
                                    : MemberExchangeStatusStore.STATE_FAILED,
                            granted == GrantOutcome.UNVERIFIED ? "回执成功，待核实到账" : "回执成功但未核实到账", "");
                    TodayLedger.pending("秒杀[" + candidate.name + "]回执成功，待核实到账，请在支付宝兑换记录确认");
                    return 0;
                }
                Status.memberPointExchangeBenefitToday(candidate.benefitId);
                MemberExchangeStatusStore.record(candidate.benefitId, candidate.name,
                        MemberExchangeStatusStore.STATE_SUCCESS, "秒杀消耗 " + candidate.point + " 积分",
                        MemberExchangeStatusStore.extractTradeNo(jo));
                TodayLedger.actual("积分兑换商品", 1, "件", "秒杀[" + candidate.name + "]纯积分兑换成功，实耗"
                        + candidate.point + "积分，耗时" + (System.currentTimeMillis() - startedAt) + "ms");
                TodayLedger.actual("兑换消耗积分", candidate.point, "积分", null);
                notifySecKillSuccess(candidate, false);
                Log.other("会员积分秒杀[" + candidate.name + "]#花费[" + candidate.point + "积分]"
                        + "#用时" + (System.currentTimeMillis() - startedAt) + "ms");
                return candidate.point;
            }
            if (MessageUtil.isRiskControl(jo)) {
                MemberExchangeStatusStore.record(candidate.benefitId, candidate.name,
                        MemberExchangeStatusStore.STATE_FAILED, "命中风控验证", "");
                if (secKillRiskHour != hour) {
                    secKillRiskHour = hour;
                    Log.record("会员积分秒杀[" + hour + "点]#命中风控验证，本整点停止尝试");
                }
                return 0;
            }
            String resultCode = jo.optString("resultCode");
            // 瞬时失败（超时/系统错误/空码）立刻原地重试一次：整点那几秒里等下一档 offset 太浪费
            if (isTransientFailure(resultCode)) {
                JSONObject joRetry = secKillRpc(candidate, candidate.strategyType);
                if (joRetry == null) {
                    return 0;
                }
                if (MemberResultPolicy.isExchangeSuccess(joRetry)) {
                    GrantOutcome granted = verifyGrant(candidate.name, candidate.point, secKillPointBalance,
                            joRetry, false);
                    if (granted != GrantOutcome.GRANTED) {
                        MemberExchangeStatusStore.record(candidate.benefitId, candidate.name,
                                granted == GrantOutcome.UNVERIFIED
                                        ? MemberExchangeStatusStore.STATE_PENDING
                                        : MemberExchangeStatusStore.STATE_FAILED,
                                granted == GrantOutcome.UNVERIFIED ? "回执成功，待核实到账" : "回执成功但未核实到账", "");
                        TodayLedger.pending("秒杀[" + candidate.name + "]重试回执成功，待核实到账，请在支付宝兑换记录确认");
                        return 0;
                    }
                    Status.memberPointExchangeBenefitToday(candidate.benefitId);
                    MemberExchangeStatusStore.record(candidate.benefitId, candidate.name,
                            MemberExchangeStatusStore.STATE_SUCCESS,
                            "秒杀消耗 " + candidate.point + " 积分",
                            MemberExchangeStatusStore.extractTradeNo(joRetry));
                    TodayLedger.actual("积分兑换商品", 1, "件", "秒杀[" + candidate.name + "]重试兑换成功，实耗"
                            + candidate.point + "积分");
                    TodayLedger.actual("兑换消耗积分", candidate.point, "积分", null);
                    notifySecKillSuccess(candidate, false);
                    Log.other("会员积分秒杀[" + candidate.name + "]#重试成功，花费" + candidate.point + "积分");
                    return candidate.point;
                }
                resultCode = joRetry.optString("resultCode", resultCode);
                jo = joRetry;
            }
            // 策略不匹配时按混合支付再抢一次（原逻辑保留，仅一次）
            if ("PARAM_ILLEGAL".equals(resultCode) || "SYSTEM_ERROR".equals(resultCode)) {
                JSONObject jo2 = secKillRpc(candidate, "POINT_CASH_PAY");
                if (jo2 != null && MemberResultPolicy.isExchangeSuccess(jo2)) {
                    Status.memberPointExchangeBenefitToday(candidate.benefitId);
                    MemberExchangeStatusStore.record(candidate.benefitId, candidate.name,
                            MemberExchangeStatusStore.STATE_PENDING, "秒杀已转混合支付，待付款", "");
                    TodayLedger.pending("秒杀[" + candidate.name + "]已切换混合支付并待付款，需"
                            + candidate.point + "积分；未计为实际消耗");
                    notifySecKillSuccess(candidate, true);
                    Log.other("会员积分秒杀[" + candidate.name + "]#切换混合支付成功");
                    return candidate.point;
                }
                if (jo2 != null && isTerminalFailure(jo2, jo2.optString("resultCode"))) {
                    markDead(candidate, jo2, jo2.optString("resultCode"));
                    return 0;
                }
            }
            String code = resultCode.isEmpty() ? "UNKNOWN" : resultCode;
            String failDesc = jo.optString("desc");
            MemberExchangeStatusStore.record(candidate.benefitId, candidate.name,
                    MemberExchangeStatusStore.STATE_FAILED,
                    codeText(code) + (failDesc.isEmpty() ? "" : "：" + failDesc), "");
            Log.i(TAG, "秒杀[" + candidate.name + "]未抢到 " + code + "(" + codeText(code) + ") "
                    + failDesc + " 用时" + (System.currentTimeMillis() - startedAt) + "ms");
            // 失败码汇总：区分「已抢光 / 已下架 / 限购 / 风控」，决定下一枪还要不要打
            if (isTerminalFailure(jo, code)) {
                markDead(candidate, jo, code);
                return 0;
            }
            Integer c = codes.get(code);
            codes.put(code, c == null ? 1 : c + 1);
        } catch (Throwable t) {
            Log.err(TAG, "secKillExchange err:", t);
        }
        return 0;
    }

    /** 按配置发送秒杀成功通知；混合支付与支付策略回退都明确提示尽快付款。 */
    private static void notifySecKillSuccess(SecKillCandidate candidate, boolean pendingPayment) {
        try {
            AntMember member = Model.getModel(AntMember.class);
            if (member == null || !Boolean.TRUE.equals(member.getMemberSecKillSuccessNotify().getValue())) {
                return;
            }
            StringBuilder content = new StringBuilder("已抢到「").append(candidate.name).append("」");
            if (candidate.point > 0) {
                content.append(pendingPayment ? "，需" : "，已消耗")
                        .append(candidate.point).append("积分");
            }
            if (pendingPayment) {
                if (isPositiveAmount(candidate.yuan)) {
                    content.append(" + ").append(candidate.yuan).append("元");
                }
                content.append("，请尽快在支付宝完成支付");
            }
            NotificationUtil.notifyMemberSecKillSuccess(content.toString());
        } catch (Throwable t) {
            // 通知失败不能影响已经成功的兑换结果
            Log.i(TAG, "秒杀成功通知发送失败：" + t);
        }
    }

    /** 记录「本整点不用再抢」的商品，并写一条明确日志。 */
    private static void markDead(SecKillCandidate candidate, JSONObject jo, String code) {
        if (secKillDeadIds.add(candidate.benefitId)) {
            saveSecKillState();
            MemberExchangeStatusStore.record(candidate.benefitId, candidate.name,
                    MemberExchangeStatusStore.STATE_FAILED,
                    codeText(code) + (jo == null || jo.optString("desc").isEmpty()
                            ? "" : "：" + jo.optString("desc")), "");
            TodayLedger.failure("秒杀[" + candidate.name + "]：" + codeText(code)
                    + (jo == null || jo.optString("desc").isEmpty() ? "" : "，" + jo.optString("desc")));
            Log.other("会员积分秒杀[" + candidate.name + "]#本次抢不到（"
                    + codeText(code) + "），本整点剩余补枪跳过"
                    + (jo == null || jo.optString("desc").isEmpty() ? "" : "#" + jo.optString("desc")));
        }
    }

    /* ==================== 工具方法 ==================== */

    /** 是否为「重试有意义」的瞬时失败：超时、系统错误、空码。 */
    private static boolean isTransientFailure(String resultCode) {
        if (resultCode == null || resultCode.isEmpty()) {
            return true;
        }
        switch (resultCode) {
            case "SYSTEM_ERROR":
            case "UNKNOWN":
            case "TIMEOUT":
            case "NETWORK_ERROR":
            case "PROCESS_FAILED":
            case "SYSTEM_BUSY":
                return true;
            default:
                return false;
        }
    }

    /** 计算下一个 HH:mm[:ss]；整点后的 5 分钟补抢窗口内仍返回本次，完全过窗才滚动到明日。 */
    private static long nextMillisOfTime(String text) {
        try {
            String[] hp = text.split(":");
            if (hp.length < 2) {
                return 0;
            }
            int h = Integer.parseInt(hp[0].trim());
            int m = Integer.parseInt(hp[1].trim());
            int s = hp.length >= 3 ? Integer.parseInt(hp[2].trim()) : 0;
            if (h < 0 || h > 23 || m < 0 || m > 59 || s < 0 || s > 59) {
                return 0;
            }
            Calendar c = Calendar.getInstance();
            c.set(Calendar.HOUR_OF_DAY, h);
            c.set(Calendar.MINUTE, m);
            c.set(Calendar.SECOND, s);
            c.set(Calendar.MILLISECOND, 0);
            long t = c.getTimeInMillis();
            if (t + SEC_KILL_RETRY_WINDOW_MS <= System.currentTimeMillis()) {
                c.add(Calendar.DAY_OF_YEAR, 1);
                t = c.getTimeInMillis();
            }
            return t;
        } catch (Throwable t) {
            return 0;
        }
    }

    private static int parsePositive(String s) {
        if (s == null || s.isEmpty()) {
            return 0;
        }
        try {
            return Math.max(0, Integer.parseInt(s.trim()));
        } catch (Throwable t) {
            return 0;
        }
    }
}
