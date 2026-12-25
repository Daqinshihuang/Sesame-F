package io.github.daqinshihuang.sesame.model.task.antForest;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import io.github.daqinshihuang.sesame.data.Model;
import io.github.daqinshihuang.sesame.data.modelFieldExt.BooleanModelField;
import io.github.daqinshihuang.sesame.data.task.ModelTask;
import io.github.daqinshihuang.sesame.model.task.antMember.MemberActionBudget;
import io.github.daqinshihuang.sesame.model.task.antMember.MemberActionPacer;
import io.github.daqinshihuang.sesame.model.task.antMember.MemberClock;
import io.github.daqinshihuang.sesame.model.task.antMember.MemberLoopGuard;
import io.github.daqinshihuang.sesame.model.task.antMember.MemberRequestGate;
import io.github.daqinshihuang.sesame.model.task.antMember.MemberResultPolicy;
import io.github.daqinshihuang.sesame.model.task.antMember.SecKillExecutor;
import io.github.daqinshihuang.sesame.model.task.antMember.ServerClockSync;
import io.github.daqinshihuang.sesame.util.Log;
import io.github.daqinshihuang.sesame.util.Status;

/**
 * 蚂蚁森林 | 活力值 12 点整点秒杀。
 *
 * <p>活力值商店的限量皮肤/挂件每天中午 12:00 开抢（低活力值兑换），
 * 原先只有 {@code vitalityExchangeBenefit} 的普通兑换：每轮固定 3 秒间隔逐个尝试，
 * 到点秒杀时既没有整点对齐，也没有毫秒级补枪，首枪还受 350ms 常规节拍拖慢。
 *
 * <p>本类对齐会员积分整点秒杀（{@code AntMemberExchange}）的成熟链路：
 * <ul>
 *   <li>调度：整点前 60 秒校时（{@code queryHomePage.now}），整点前 20 秒预热并强刷商品清单，
 *       整点前 5 秒焐热通道，整点起按 0/150/300/500/800/1200/1800/2500/4000/7000ms 连打，
 *       之后 30/60/120/180/300 秒补抢，窗口 5 分钟；</li>
 *   <li>候选：只来自「活力值 | 秒杀列表」勾选项，勾选顺序即开抢顺序；未勾选时不发起任何兑换；</li>
 *   <li>门控：零等待节拍（{@code sleep()} 不等待）、单轮 250 次、同 SKU 最多 20 枪、
 *       每日预算占用 {@code forest.mall}（活力值商店分类）、风控立即停本整点；</li>
 *   <li>结果：成功写当日已兑次数；已抢光/已下架/达上限/活力值不足当日不再抢；
 *       「秒杀未开始」等下一枪；风控/繁忙按分级收敛，不误伤森林主流程。</li>
 * </ul>
 *
 * <p>配置项在 {@link AntForestV2}：{@code vitalitySecKill}（活力值丨12点秒杀）、
 * {@code vitality_SecKillList}（活力值 | 秒杀列表）。
 */
public final class ForestVitalitySecKill {

    private static final String TAG = "ForestVitalitySecKill";

    /** 每天开抢整点：中午 12 点。 */
    static final int SECKILL_HOUR = 12;
    /** 预热提前量：整点前 20 秒拉商品清单、重建候选。 */
    static final long PREWARM_MS = 20_000L;
    /** 校时提前量：整点前 60 秒开始采样（校时结果 TTL 60 秒，刚好覆盖到整点）。 */
    static final long CLOCK_EARLY_MS = 60_000L;
    /** 通道预热提前量：整点前 5 秒发一次轻量请求焐热连接。 */
    static final long HOT_MS = 5_000L;
    /** 到点后的密集连打偏移：首枪踩整点，随后毫秒级补枪。 */
    static final long[] BURST_OFFSETS_MS = {
            0L, 150L, 300L, 500L, 800L, 1_200L, 1_800L, 2_500L, 4_000L, 7_000L
    };
    /** 密集连打之后的稀疏补抢，直到 5 分钟窗口结束。 */
    static final long[] LATE_OFFSETS_MS = {
            30_000L, 60_000L, 120_000L, 180_000L, 300_000L
    };
    /** 补抢窗口：整点后 5 分钟内仍可补枪。 */
    static final long RETRY_WINDOW_MS = 300_000L;
    /** 首枪并发件数：勾选靠前的几件同时发，省掉串行排队的几百毫秒。 */
    static final int FIRST_SHOT_PARALLEL = 5;
    /** 单轮（一个整点）最多请求次数。 */
    static final int MAX_ROUND_REQUESTS = 250;
    /** 单个 SKU 一个整点最多尝试次数（15 档偏移 + 补枪余量）。 */
    static final int MAX_ATTEMPTS_PER_SKU = 20;
    /** 连续失败熔断阈值（瞬时异常；单件业务失败不会计入）。 */
    static final int MAX_CONSECUTIVE_FAILURES = 30;

    /** 子任务分组：与森林主流程一致，复用 ModelTask 调度。 */
    private static final String CHILD_GROUP = "antForest";
    /** 当日不再抢的持久化标记前缀（已抢光/已下架/达上限/活力值不足）。 */
    private static final String FLAG_SECKILL_END = "forest::secKillEnd::";

    /**
     * 秒杀枪专用闸门：节拍间隔/抖动为 0（{@code sleep()} 不等待），只做熔断检查、
     * 同 SKU 尝试上限与每日预算（复用森林商城的 活力值商店 分类）。
     */
    private static final MemberRequestGate GATE = new MemberRequestGate(
            "forestVitalitySecKill",
            new MemberActionPacer(MAX_ROUND_REQUESTS, 0L, 0L, MAX_CONSECUTIVE_FAILURES),
            new MemberLoopGuard(MAX_ROUND_REQUESTS, 2, MAX_ATTEMPTS_PER_SKU,
                    MAX_CONSECUTIVE_FAILURES, 2),
            ForestBudget::consume);

    /** 当前秒杀轮次标识：业务日 + 12 点；同一整点的多档补枪共用轮内计数。 */
    private static volatile String roundKey = "";
    /** 本轮目标整点（服务端毫秒时间戳）。 */
    private static volatile long roundTarget = 0L;
    /** 命中风控的本轮目标整点：本轮不再发请求。 */
    private static volatile long riskTarget = -1L;
    /** 本机时钟与服务端时钟的偏差（服务端 - 本机，毫秒）。 */
    private static volatile long serverOffsetMs = 0L;
    private static volatile boolean serverOffsetKnown = false;
    private static volatile long serverOffsetSyncedAt = 0L;
    /** 预热产出的候选（按勾选顺序）。 */
    private static final List<String> candidates = new java.util.concurrent.CopyOnWriteArrayList<>();
    /** 当日已确认抢不到/不能抢的 SKU（进程内去重，日志只提示一次）。 */
    private static volatile String deadDayKey = "";
    private static final Set<String> deadSkus = Collections.synchronizedSet(new HashSet<String>());
    /** 本整点（同一轮次）已成功抢到的 SKU：末次补枪的总结按轮次口径输出，而不是只看最后一枪。 */
    private static final Set<String> roundSuccess = Collections.synchronizedSet(new HashSet<String>());
    /** 候选为空只提示一次，避免每一枪刷一行。 */
    private static volatile boolean emptyLogged = false;
    /** 找不到 spuId 的 SKU 只提示一次。 */
    private static final Set<String> missingLogged = Collections.synchronizedSet(new HashSet<String>());
    /** 最近一次排程时间：避免同一轮森林任务反复重排相同子任务。 */
    private static volatile long lastScheduleAt = 0L;
    private static volatile long lastScheduleTarget = 0L;

    private ForestVitalitySecKill() {
    }

    /** 兑换响应分级（秒杀专用，与常规森林模块的结果口径分开：秒杀未开始/已抢光等语义不同）。 */
    enum Outcome {
        /** 兑换成功。 */
        SUCCESS,
        /** 当日已兑换过（幂等）。 */
        ALREADY_DONE,
        /** 秒杀未开始：下一枪继续。 */
        NOT_STARTED,
        /** 系统繁忙：下一枪继续。 */
        BUSY,
        /** 已抢光/库存不足/已兑完：本日不再抢。 */
        SOLD_OUT,
        /** 达上限/已结束/已下架/超出限购：本日不再抢。 */
        LIMIT,
        /** 活力值不足：本日不再抢。 */
        INSUFFICIENT,
        /** 命中风控验证：本整点停止。 */
        RISK,
        /** 登录失效/参数非法等终态：本日不再抢。 */
        TERMINAL,
        /** 无法识别：下一枪继续。 */
        UNKNOWN
    }

    /* ==================== 调度入口 ==================== */

    /**
     * 模型启动 / 重载 / 切号后补排：{@code ModelTask.stopTask()} 会清空模型下全部子任务，
     * 如果不在初始化完成后重排一次，正巧在整点前重载就整轮没有任何执行。
     */
    public static void rearm() {
        try {
            AntForestV2 model = Model.getModel(AntForestV2.class);
            if (model == null || !isEnabled(model)) {
                return;
            }
            // 子任务已被 stopTask 清空：忽略「同目标整点已排过」的短路，强制重排
            lastScheduleTarget = 0L;
            lastScheduleAt = 0L;
            scheduleIfNeeded(model);
        } catch (Throwable t) {
            Log.err(TAG, "rearm err:", t);
        }
    }

    /**
     * 森林每轮入口调用：开启时按最近一个 12:00 排预热、校时、连打与补枪。
     * <p>同一目标整点只排一次：run()/manual() 高频触发，重复排会反复取消并重投已有子任务；
     * 重载/切号被 stopTask 清空的情况由 {@link #rearm()} 强制补排。
     */
    public static void scheduleIfNeeded(AntForestV2 model) {
        try {
            if (model == null || !isEnabled(model)) {
                return;
            }
            long now = System.currentTimeMillis();
            long target = nextNoonMillis(now);
            if (target == lastScheduleTarget) {
                return;
            }
            schedule(model, target, now);
        } catch (Throwable t) {
            Log.err(TAG, "scheduleIfNeeded err:", t);
        }
    }

    private static boolean isEnabled(AntForestV2 model) {
        BooleanModelField field = model.getVitalitySecKill();
        return field != null && Boolean.TRUE.equals(field.getValue());
    }

    /** 当前是否仍启用：已排好的子任务在开关被关掉后到点直接退出，不发请求。 */
    private static boolean isEnabledNow() {
        AntForestV2 model = Model.getModel(AntForestV2.class);
        return model != null && isEnabled(model);
    }

    /**
     * 最近一个整点（中午 12:00，北京业务时区）。
     * <p>仍在 5 分钟补抢窗口内时返回今天的 12:00（让进程晚启动也能补枪），完全过窗后滚到明天。
     */
    static long nextNoonMillis(long nowMillis) {
        java.util.Calendar c = java.util.Calendar.getInstance(MemberClock.BUSINESS_TZ);
        c.setTimeInMillis(nowMillis);
        c.set(java.util.Calendar.HOUR_OF_DAY, SECKILL_HOUR);
        c.set(java.util.Calendar.MINUTE, 0);
        c.set(java.util.Calendar.SECOND, 0);
        c.set(java.util.Calendar.MILLISECOND, 0);
        long t = c.getTimeInMillis();
        if (t + RETRY_WINDOW_MS + 5_000L < nowMillis) {
            c.add(java.util.Calendar.DAY_OF_YEAR, 1);
            t = c.getTimeInMillis();
        }
        return t;
    }

    private static void schedule(AntForestV2 model, long target, long now) {
        int scheduled = 0;
        long prewarmAt = target - PREWARM_MS;
        if (prewarmAt > now && model.addChildTask(new ModelTask.ChildModelTask(
                "ForestVitalityWarm_" + target, CHILD_GROUP,
                () -> prewarm(target), prewarmAt))) {
            scheduled++;
        }
        long clockAt = target - CLOCK_EARLY_MS;
        if (clockAt > now && model.addChildTask(new ModelTask.ChildModelTask(
                "ForestVitalityClock_" + target, CHILD_GROUP,
                ForestVitalitySecKill::calibrateClock, clockAt))) {
            scheduled++;
        }
        long hotAt = target - HOT_MS;
        if (hotAt > now && model.addChildTask(new ModelTask.ChildModelTask(
                "ForestVitalityHot_" + target, CHILD_GROUP,
                () -> hotChannel(target), hotAt))) {
            scheduled++;
        }
        for (long offset : BURST_OFFSETS_MS) {
            if (scheduleShot(model, target, offset, now)) {
                scheduled++;
            }
        }
        for (long offset : LATE_OFFSETS_MS) {
            if (scheduleShot(model, target, offset, now)) {
                scheduled++;
            }
        }
        // 进程在整点后才启动/重载：连打时间点都已过去，窗口内立即补一枪，而不是干等下一轮
        long lateBy = now - target;
        if (lateBy > 0 && lateBy < RETRY_WINDOW_MS && model.addChildTask(new ModelTask.ChildModelTask(
                "ForestVitalityShot_" + target + "_resume", CHILD_GROUP,
                () -> executeShot(target, lateBy), 0L))) {
            scheduled++;
            Log.i(TAG, "活力值秒杀已过整点 " + (lateBy / 1000) + "s，立即补一枪");
        }
        if (scheduled > 0) {
            lastScheduleTarget = target;
            lastScheduleAt = now;
            Log.i(TAG, "已调度活力值秒杀 12:00（" + Math.max(0, target - now) / 1000
                    + "s 后，预热1次+连打" + BURST_OFFSETS_MS.length
                    + "次+补抢" + LATE_OFFSETS_MS.length + "次）");
        }
    }

    private static boolean scheduleShot(AntForestV2 model, long target, long offset, long now) {
        long execTime = target + offset;
        if (execTime < now) {
            return false;
        }
        return model.addChildTask(new ModelTask.ChildModelTask(
                "ForestVitalityShot_" + target + "_" + offset, CHILD_GROUP,
                () -> executeShot(target, offset), execTime));
    }

    /** 本轮秒杀闸门只在一个整点内重置；同一整点的 15 档补枪共用轮内计数。 */
    private static void beginSecKillRound(long target) {
        String key = MemberClock.todayKey(target) + "#" + SECKILL_HOUR;
        if (!key.equals(roundKey)) {
            roundKey = key;
            roundTarget = target;
            riskTarget = -1L;
            GATE.beginRound();
            emptyLogged = false;
            missingLogged.clear();
            roundSuccess.clear();
            resetDeadIfNewDay(target);
        }
    }

    private static void resetDeadIfNewDay(long target) {
        String day = MemberClock.todayKey(target);
        if (!day.equals(deadDayKey)) {
            deadDayKey = day;
            deadSkus.clear();
        }
    }

    static boolean isStopped() {
        return GATE.isStopped();
    }

    /* ==================== 预热 / 校时 / 通道预热 ==================== */

    /** 读取勾选列表（保持勾选顺序、去重去空）。 */
    static List<String> orderedSkus(Set<String> selected) {
        List<String> list = new ArrayList<>();
        if (selected == null) {
            return list;
        }
        for (String s : selected) {
            if (s == null) {
                continue;
            }
            String id = s.trim();
            if (!id.isEmpty() && !list.contains(id)) {
                list.add(id);
            }
        }
        return list;
    }

    private static List<String> selectedSkus() {
        try {
            AntForestV2 model = Model.getModel(AntForestV2.class);
            if (model == null || model.getVitality_SecKillList() == null) {
                return new ArrayList<>();
            }
            return orderedSkus(model.getVitality_SecKillList().getValue());
        } catch (Throwable t) {
            return new ArrayList<>();
        }
    }

    /** 整点前预热：校时（如未校）→ 强刷商品清单 → 按勾选顺序重建候选并写一条计划日志。 */
    private static void prewarm(long target) {
        try {
            if (!isEnabledNow()) {
                return;
            }
            beginSecKillRound(target);
            List<String> selected = selectedSkus();
            if (selected.isEmpty()) {
                emptyLogged = true;
                Log.record("活力值秒杀[12点]预热：未勾选商品（配置-森林-「活力值 | 秒杀列表」），整点不发起兑换");
                return;
            }
            if (!serverOffsetKnown || ServerClockSync.expired(serverOffsetSyncedAt, System.currentTimeMillis())) {
                calibrateClock();
            }
            boolean refreshed = AntForestMall.refreshSkuInfoForSecKill();
            buildCandidates(selected, true);
            Log.record("活力值秒杀[12点]预热完成#候选" + candidates.size() + "件"
                    + (refreshed ? "" : "#商品清单刷新失败，沿用旧缓存")
                    + "#已校时" + (serverOffsetKnown ? serverOffsetMs + "ms" : "未取到服务端时间"));
            Log.i(TAG, "距整点 " + Math.max(0, target - System.currentTimeMillis()) + "ms");
        } catch (Throwable t) {
            Log.err(TAG, "prewarm err:", t);
        }
    }

    /** 整点前 5 秒：发一次轻量查询焐热连接，并用最新配置/缓存重建候选（防用户刚改勾选）。 */
    private static void hotChannel(long target) {
        try {
            if (!isEnabledNow()) {
                return;
            }
            beginSecKillRound(target);
            long t0 = System.currentTimeMillis();
            sendBenign("hot", AntForestRpcCall::queryVitalityStoreIndexUngated);
            long rtt = System.currentTimeMillis() - t0;
            List<String> selected = selectedSkus();
            if (!selected.isEmpty()) {
                if (AntForestMall.getSkuInfo(selected.get(0)) == null) {
                    AntForestMall.refreshSkuInfoForSecKill();
                }
                buildCandidates(selected, false);
            }
            Log.i(TAG, "通道预热完成 rtt=" + rtt + "ms 候选" + candidates.size() + "件");
        } catch (Throwable t) {
            Log.err(TAG, "hotChannel err:", t);
        }
    }

    private static void buildCandidates(List<String> selected, boolean logPlan) {
        candidates.clear();
        for (String skuId : selected) {
            JSONObject sku = AntForestMall.getSkuInfo(skuId);
            if (sku == null || sku.optString("spuId").isEmpty()) {
                if (missingLogged.add(skuId)) {
                    Log.i(TAG, "活力值秒杀：找不到商品[" + skuId + "]的 spuId，已跳过（可到「活力值 | 兑换权益」刷新清单）");
                }
                continue;
            }
            candidates.add(skuId);
        }
        if (logPlan && !candidates.isEmpty()) {
            StringBuilder plan = new StringBuilder("活力值秒杀[12点]候选顺序：");
            for (int i = 0; i < candidates.size(); i++) {
                String skuId = candidates.get(i);
                JSONObject sku = AntForestMall.getSkuInfo(skuId);
                String name = sku == null ? skuId : sku.optString("skuName", skuId);
                plan.append(i == 0 ? "" : " → ").append(i + 1).append('.').append(name);
            }
            Log.record(plan.toString());
        }
    }

    /** 用一次主页查询的 now 采样服务端时间，采用多点中位数降低 RTT 抖动误差。 */
    private static void calibrateClock() {
        try {
            if (!isEnabledNow()) {
                return;
            }
            List<ServerClockSync.Sample> samples = new ArrayList<>(3);
            for (int i = 0; i < 3; i++) {
                long t0 = System.currentTimeMillis();
                JSONObject jo = sendBenign("clock:" + i, AntForestRpcCall::queryHomePageUngated);
                long t1 = System.currentTimeMillis();
                if (jo == null) {
                    continue;
                }
                long server = jo.optLong("now", 0L);
                if (server <= 0) {
                    server = jo.optLong("serverTime", 0L);
                }
                if (server <= 0) {
                    continue;
                }
                if (server < 100_000_000_000L) {
                    server *= 1000L;
                }
                samples.add(new ServerClockSync.Sample(t0, server, t1));
                if (GATE.isStopped()) {
                    break;
                }
            }
            long offset = ServerClockSync.medianOffset(samples);
            if (offset == Long.MIN_VALUE) {
                return;
            }
            serverOffsetMs = offset;
            serverOffsetKnown = true;
            serverOffsetSyncedAt = System.currentTimeMillis();
            Log.i(TAG, "时钟校准 offset=" + offset + "ms 样本=" + samples.size());
        } catch (Throwable t) {
            Log.err(TAG, "calibrateClock err:", t);
        }
    }

    /* ==================== 到点连打 ==================== */

    private static void executeShot(long target, long offset) {
        try {
            AntForestV2 model = Model.getModel(AntForestV2.class);
            if (model != null && !isEnabled(model)) {
                return;
            }
            beginSecKillRound(target);
            // 服务端按自己的整点放库存：本机快/慢多少就整体挪多少
            long fireLocal = ServerClockSync.localFireMillis(target + offset, serverOffsetMs,
                    serverOffsetKnown, serverOffsetSyncedAt);
            spinUntil(fireLocal);
            long delta = System.currentTimeMillis() - fireLocal;
            Log.i(TAG, "活力值秒杀触达+" + offset + "ms#实际偏差" + delta + "ms"
                    + (serverOffsetKnown ? "#已校时" + serverOffsetMs + "ms" : "#未校时"));
            burst(target, offset);
        } catch (Throwable t) {
            Log.err(TAG, "executeShot err:", t);
        } finally {
            // 仅窗口末次尝试滚动到下一轮，避免同一整点的多次尝试各排一遍下一轮
            if (offset >= RETRY_WINDOW_MS) {
                rescheduleNextDay(target);
            }
        }
    }

    /** 最后几十毫秒用自旋对齐，避免 Thread.sleep 的毫秒抖动错过库存。 */
    private static void spinUntil(long targetMillis) {
        long remain = targetMillis - System.currentTimeMillis();
        if (remain <= 0) {
            return;
        }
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

    private static void burst(long target, long offset) {
        try {
            boolean finalPass = offset >= RETRY_WINDOW_MS;
            if (riskTarget == target || GATE.isStopped()) {
                return;
            }
            if (candidates.isEmpty()) {
                List<String> selected = selectedSkus();
                if (!selected.isEmpty()) {
                    buildCandidates(selected, false);
                }
            }
            if (candidates.isEmpty()) {
                if (!emptyLogged) {
                    emptyLogged = true;
                    Log.record("活力值秒杀[12点]#没有可抢商品（先在「活力值 | 兑换权益」刷新清单，再到「活力值 | 秒杀列表」勾选）");
                }
                return;
            }
            long startedAt = System.currentTimeMillis();
            int done = 0;
            int skipped = 0;
            Map<String, Integer> reasons = new LinkedHashMap<>();
            List<String> todo = new ArrayList<>();
            for (String skuId : candidates) {
                if (isSettledToday(skuId)) {
                    skipped++;
                    continue;
                }
                JSONObject sku = AntForestMall.getSkuInfo(skuId);
                if (sku == null || sku.optString("spuId").isEmpty()) {
                    skipped++;
                    continue;
                }
                todo.add(skuId);
            }
            Set<String> attempted = new HashSet<>();
            if (offset == 0 && todo.size() > 1 && !GATE.isStopped()) {
                done += firstShotParallel(target, todo, reasons, attempted);
            }
            for (String skuId : todo) {
                if (riskTarget == target || GATE.isStopped()) {
                    break;
                }
                if (attempted.contains(skuId)) {
                    continue;
                }
                if (isSettledToday(skuId)) {
                    continue;
                }
                if (attempt(target, skuId, reasons)) {
                    done++;
                }
            }
            Log.i(TAG, "活力值秒杀+" + offset + "ms：候选" + todo.size() + "件，成功" + done
                    + "件，跳过" + skipped + "件，耗时" + (System.currentTimeMillis() - startedAt) + "ms"
                    + (riskTarget == target ? "（命中风控，本整点停止尝试）"
                    : GATE.isStopped() ? "（闸门熔断：" + GATE.pacerStopReason() + "/" + GATE.guardStopReason() + "）"
                    : ""));
            if (finalPass) {
                int pending = 0;
                for (String skuId : candidates) {
                    if (!isSettledToday(skuId)) {
                        pending++;
                    }
                }
                Log.other("活力值秒杀[12点]结束：本轮成功" + roundSuccess.size() + "件（本枪" + done
                        + "件），本日已停抢" + deadSkus.size() + "件，仍在售未抢到" + pending + "件"
                        + (reasons.isEmpty() ? "" : "#未中原因" + describeReasons(reasons)));
            }
        } catch (Throwable t) {
            Log.err(TAG, "burst err:", t);
        }
    }

    /** 首枪并发：勾选靠前的几件同时发，最多等 2.5 秒；后续档位走串行补枪。 */
    private static int firstShotParallel(long target, List<String> todo,
                                         Map<String, Integer> reasons, Set<String> attempted) {
        List<String> heads = new ArrayList<>();
        for (String skuId : todo) {
            heads.add(skuId);
            if (heads.size() >= FIRST_SHOT_PARALLEL) {
                break;
            }
        }
        int n = heads.size();
        if (n <= 1) {
            return 0;
        }
        AtomicInteger ok = new AtomicInteger();
        Map<String, Integer> syncReasons = Collections.synchronizedMap(reasons);
        Set<String> syncAttempted = Collections.synchronizedSet(attempted);
        List<Runnable> tasks = new ArrayList<>(n);
        StringBuilder names = new StringBuilder();
        for (String skuId : heads) {
            JSONObject sku = AntForestMall.getSkuInfo(skuId);
            String name = sku == null ? skuId : sku.optString("skuName", skuId);
            names.append(names.length() == 0 ? "" : "、").append(name);
            syncAttempted.add(skuId);
            tasks.add(() -> {
                if (attempt(target, skuId, syncReasons)) {
                    ok.incrementAndGet();
                }
            });
        }
        SecKillExecutor.runAndWait(tasks, SecKillExecutor.DEFAULT_JOIN_TIMEOUT_MS);
        Log.i(TAG, "首枪并发" + n + "件（" + names + "），成功" + ok.get());
        return ok.get();
    }

    /** 单件兑换一次；返回是否抢到。 */
    private static boolean attempt(long target, String skuId, Map<String, Integer> reasons) {
        try {
            if (riskTarget == target || GATE.isStopped()) {
                return false;
            }
            JSONObject sku = AntForestMall.getSkuInfo(skuId);
            if (sku == null) {
                return false;
            }
            String spuId = sku.optString("spuId");
            String name = sku.optString("skuName", skuId);
            if (spuId.isEmpty()) {
                return false;
            }
            if (!GATE.tryRequest("shot:" + skuId, MAX_ATTEMPTS_PER_SKU)
                    || !GATE.consumeBudget(MemberActionBudget.CAT_FOREST_MALL)) {
                return false;
            }
            long t0 = System.currentTimeMillis();
            JSONObject jo = null;
            try {
                String raw = AntForestRpcCall.exchangeBenefitUngated(spuId, skuId);
                jo = parse(raw);
            } catch (Throwable t) {
                GATE.record(MemberResultPolicy.Outcome.RETRYABLE);
                Log.i(TAG, "活力值秒杀[" + name + "]请求异常：" + t.getClass().getSimpleName());
                return false;
            }
            long cost = System.currentTimeMillis() - t0;
            Outcome outcome = classifyExchange(jo);
            GATE.record(gateOutcome(outcome));
            switch (outcome) {
                case SUCCESS: {
                    Status.vitalityExchangeBenefitToday(skuId);
                    roundSuccess.add(skuId);
                    int count = Status.getVitalityExchangeBenefitCountToday(skuId);
                    Log.forest("活力值秒杀🎯[" + name + "]#第" + count + "次#用时" + cost + "ms");
                    return true;
                }
                case ALREADY_DONE:
                    markDead(skuId);
                    addReason(reasons, "已兑换过");
                    Log.other("活力值秒杀[" + name + "]#今日已兑换过，本日不再抢");
                    return false;
                case NOT_STARTED:
                    addReason(reasons, "秒杀未开始");
                    Log.i(TAG, "活力值秒杀[" + name + "]秒杀未开始，等下一枪 " + cost + "ms");
                    return false;
                case BUSY:
                    addReason(reasons, "系统繁忙");
                    Log.i(TAG, "活力值秒杀[" + name + "]系统繁忙，等下一枪 " + cost + "ms");
                    return false;
                case SOLD_OUT:
                    markDead(skuId);
                    addReason(reasons, "已抢光/库存不足");
                    Log.other("活力值秒杀[" + name + "]#已抢光或库存不足，本日不再抢");
                    return false;
                case LIMIT:
                    markDead(skuId);
                    addReason(reasons, "达上限/已结束");
                    Log.other("活力值秒杀[" + name + "]#" + reasonText(jo, "达上限或已结束") + "，本日不再抢");
                    return false;
                case INSUFFICIENT:
                    markDead(skuId);
                    addReason(reasons, "活力值不足");
                    Log.record("活力值秒杀[" + name + "]#活力值不足，跳过");
                    return false;
                case RISK:
                    riskTarget = target;
                    addReason(reasons, "风控");
                    GATE.record(MemberResultPolicy.Outcome.RISK_CONTROL);
                    Log.record("活力值秒杀[12点]#命中风控验证，本整点停止尝试");
                    return false;
                case TERMINAL:
                    markDead(skuId);
                    addReason(reasons, "终态失败");
                    Log.other("活力值秒杀[" + name + "]#" + reasonText(jo, "终态失败") + "，本日不再抢");
                    return false;
                case UNKNOWN:
                default:
                    addReason(reasons, "未知结果");
                    Log.i(TAG, "活力值秒杀[" + name + "]未抢到 " + cost + "ms " + reasonText(jo, ""));
                    return false;
            }
        } catch (Throwable t) {
            Log.err(TAG, "attempt err:", t);
            return false;
        }
    }

    private static void addReason(Map<String, Integer> reasons, String text) {
        Integer c = reasons.get(text);
        reasons.put(text, c == null ? 1 : c + 1);
    }

    private static String describeReasons(Map<String, Integer> reasons) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, Integer> e : reasons.entrySet()) {
            if (sb.length() > 0) {
                sb.append('；');
            }
            sb.append(e.getKey()).append('×').append(e.getValue());
        }
        return sb.toString();
    }

    /** 是否今日已结束（成功过 / 已判无货下架 / 已写当日停抢标记）。 */
    private static boolean isSettledToday(String skuId) {
        return Status.getVitalityExchangeBenefitCountToday(skuId) > 0
                || deadSkus.contains(skuId)
                || Status.hasFlagToday(FLAG_SECKILL_END + skuId);
    }

    private static void markDead(String skuId) {
        deadSkus.add(skuId);
        Status.flagToday(FLAG_SECKILL_END + skuId);
    }

    /* ==================== 秒杀响应分级 ==================== */

    /**
     * 秒杀兑换响应分级。
     * <p>顺序：风控 > 成功/幂等 > 未开始 > 活力值不足 > 抢光/库存 > 达上限/已结束 > 繁忙 > 终态 > 未知。
     * 「未开始」优先于其它失败：整点前后服务端可能回「秒杀未开始」，此时下一枪还有机会。
     */
    static Outcome classifyExchange(JSONObject jo) {
        if (jo == null) {
            return Outcome.UNKNOWN;
        }
        if (jo.optBoolean("serverGuardReplay", false)) {
            return Outcome.ALREADY_DONE;
        }
        if (isExchangeOk(jo)) {
            return Outcome.SUCCESS;
        }
        String text = textOf(jo);
        String lower = text.toLowerCase(Locale.ROOT);
        if (text.contains("1009") || text.contains("人气太旺") || text.contains("验证后继续")
                || text.contains("风控") || text.contains("安全验证") || text.contains("操作频繁")
                || text.contains("操作过于频繁") || text.contains("风险操作") || text.contains("账号异常")
                || text.contains("CAPTCHA") || text.contains("封禁") || text.contains("CHEATING")) {
            return Outcome.RISK;
        }
        if (text.contains("秒杀未开始") || text.contains("尚未开始") || text.contains("还未开始")
                || text.contains("还没开始") || text.contains("活动未开始") || text.contains("未开始")
                || lower.contains("not start")) {
            return Outcome.NOT_STARTED;
        }
        if (text.contains("已兑换") || text.contains("已经兑换") || text.contains("重复兑换")
                || text.contains("已参与")) {
            return Outcome.ALREADY_DONE;
        }
        if (text.contains("活力值不足") || text.contains("活力值不够") || text.contains("活力值余额不足")) {
            return Outcome.INSUFFICIENT;
        }
        if (text.contains("库存不足") || text.contains("库存量不足") || text.contains("已抢光")
                || text.contains("已抢完") || text.contains("已售罄") || text.contains("已兑完")
                || text.contains("兑完") || text.contains("抢光") || text.contains("抢完")) {
            return Outcome.SOLD_OUT;
        }
        if (text.contains("兑换达上限") || text.contains("已达上限") || text.contains("达到上限")
                || text.contains("超过上限") || text.contains("超出限购") || text.contains("限购")
                || text.contains("今日上限") || text.contains("次数上限") || text.contains("次数已达")
                || text.contains("秒杀已结束") || text.contains("活动已结束") || text.contains("活动结束")
                || text.contains("已结束") || text.contains("已下架") || text.contains("下架")) {
            return Outcome.LIMIT;
        }
        if (text.contains("系统繁忙") || text.contains("服务繁忙") || text.contains("稍后再试")
                || text.contains("稍后重试") || text.contains("开小差") || text.contains("系统拥挤")
                || text.contains("系统异常") || text.contains("超时") || lower.contains("timeout")
                || text.contains("3000") || text.contains("102")) {
            return Outcome.BUSY;
        }
        if (text.contains("1004") || text.contains("参数非法") || text.contains("参数错误")
                || text.contains("未登录") || text.contains("登录") || text.contains("SESSION")
                || text.contains("TOKEN") || text.contains("token") || text.contains("400000040")) {
            return Outcome.TERMINAL;
        }
        return Outcome.UNKNOWN;
    }

    /** 兑换成功判定：与 MessageUtil.checkResultCode 口径一致，但不在每次补枪时打印错误日志。 */
    private static boolean isExchangeOk(JSONObject jo) {
        if (jo == null) {
            return false;
        }
        if (jo.optBoolean("success", false) && "处理成功".equals(jo.optString("desc"))) {
            return true;
        }
        if (jo.optBoolean("isSuccess", false) && !jo.has("resultCode")) {
            return true;
        }
        Object rc = jo.opt("resultCode");
        if (rc instanceof String) {
            String code = ((String) rc).trim();
            return "SUCCESS".equalsIgnoreCase(code) || "100".equals(code);
        }
        if (rc instanceof Integer) {
            return ((Integer) rc) == 200;
        }
        return false;
    }

    /** 响应里拼接常见错误文案字段，便于统一判词。 */
    private static String textOf(JSONObject jo) {
        if (jo == null) {
            return "";
        }
        String[] fields = {"errorMessage", "errorMsg", "desc", "resultDesc", "resultView",
                "memo", "resultMsg", "resultCode", "code", "msg", "message"};
        StringBuilder sb = new StringBuilder();
        for (String f : fields) {
            String v = jo.optString(f, "");
            if (v != null && !v.isEmpty()) {
                sb.append(v).append(' ');
            }
        }
        return sb.toString().trim();
    }

    private static String reasonText(JSONObject jo, String fallback) {
        String text = textOf(jo);
        if (text.isEmpty()) {
            return fallback;
        }
        return text.length() > 60 ? text.substring(0, 60) : text;
    }

    /**
     * 业务结果 → 闸门健康结果：单件「无货/上限/已结束」不能熔断整轮（同批其它商品还要抢）；
     * 未开始/繁忙也按成功登记，避免连续几枪「未开始」就把整轮误熔断；风控立即熔断。
     */
    static MemberResultPolicy.Outcome gateOutcome(Outcome outcome) {
        if (outcome == null) {
            return MemberResultPolicy.Outcome.RETRYABLE;
        }
        switch (outcome) {
            case RISK:
                return MemberResultPolicy.Outcome.RISK_CONTROL;
            case TERMINAL:
                return MemberResultPolicy.Outcome.ALREADY_DONE;
            case SUCCESS:
                return MemberResultPolicy.Outcome.SUCCESS;
            case ALREADY_DONE:
            case NOT_STARTED:
            case BUSY:
            case SOLD_OUT:
            case LIMIT:
            case INSUFFICIENT:
            case UNKNOWN:
            default:
                return MemberResultPolicy.Outcome.SUCCESS;
        }
    }

    /* ==================== RPC 门控通道 ==================== */

    /** 预热/查询类请求：经零等待闸门，按森林统一分级登记；拒绝或异常返回 null。 */
    private static JSONObject send(String key, ThrowingSupplier supplier) {
        if (GATE.isStopped() || !GATE.tryRequest(key, 4)
                || !GATE.consumeBudget(MemberActionBudget.CAT_FOREST_MALL)) {
            return null;
        }
        JSONObject jo;
        try {
            jo = parse(supplier.get());
        } catch (Throwable t) {
            GATE.record(MemberResultPolicy.Outcome.RETRYABLE);
            Log.i(TAG, "活力值秒杀请求异常[" + key + "]：" + t.getClass().getSimpleName());
            return null;
        }
        if (jo == null) {
            GATE.record(MemberResultPolicy.Outcome.RETRYABLE);
            return null;
        }
        GATE.record(ForestRequestGate.classify(jo));
        return jo;
    }

    /** 校时/通道预热：只要响应是合法 JSON 就视为通道正常，不使用业务成功口径（主页/商城索引无统一结果码）。 */
    private static JSONObject sendBenign(String key, ThrowingSupplier supplier) {
        if (GATE.isStopped() || !GATE.tryRequest(key, 2)
                || !GATE.consumeBudget(MemberActionBudget.CAT_FOREST_MALL)) {
            return null;
        }
        JSONObject jo;
        try {
            jo = parse(supplier.get());
        } catch (Throwable t) {
            GATE.record(MemberResultPolicy.Outcome.RETRYABLE);
            return null;
        }
        if (jo == null) {
            GATE.record(MemberResultPolicy.Outcome.RETRYABLE);
            return null;
        }
        GATE.record(MemberResultPolicy.Outcome.SUCCESS);
        return jo;
    }

    /** 活力值商店清单（预热强制刷新时由 AntForestMall 调用）。 */
    static JSONObject itemList(String labelType, int startIndex) {
        return send("item:" + labelType + ":" + startIndex,
                () -> AntForestRpcCall.itemListUngated(labelType, startIndex));
    }

    private interface ThrowingSupplier {
        String get() throws Throwable;
    }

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

    /** 本轮结束后滚动到下一个整点（明天 12:00）并重排。 */
    private static void rescheduleNextDay(long target) {
        try {
            AntForestV2 model = Model.getModel(AntForestV2.class);
            if (model == null || !isEnabled(model)) {
                return;
            }
            long next = nextNoonMillis(target + RETRY_WINDOW_MS + 60_000L);
            schedule(model, next, System.currentTimeMillis());
        } catch (Throwable t) {
            Log.err(TAG, "rescheduleNextDay err:", t);
        }
    }
}
