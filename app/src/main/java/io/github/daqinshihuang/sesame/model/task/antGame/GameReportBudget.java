package io.github.daqinshihuang.sesame.model.task.antGame;

import org.json.JSONObject;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

import io.github.daqinshihuang.sesame.data.PerformanceMode;

/**
 * 游戏上报「每日预算」：按账号 + 北京业务日落盘，限制每个小游戏 / 全局的每日上报次数，
 * 并提供最小请求间隔（由调用方 sleep）。
 *
 * <p>现状问题（antGame/ 模块）：
 * <ul>
 *   <li>{@code GameTask.report / reportSync} 与 {@code GameSpecPlayer.reportSync}
 *       唯一的次数约束是本次 {@code eggCount * requestsPerEgg}，没有「当天总量」概念：
 *       任务重跑、切号回来、进程重启后都会从零重来，一天内反复请求外部游戏服
 *       （直连第三方域名、绕过支付宝网关，是风控最敏感的部分）；</li>
 *   <li>没有最小请求间隔，单轮循环只靠 1–3s 随机 sleep，跨游戏/跨入口并发时请求会叠加；</li>
 *   <li>没有任何落盘记录，进程被杀后无法知道当天已上报多少次。</li>
 * </ul>
 *
 * <p>本类通过 {@link Store}（由接入方用 FileUtil 落盘到 {@code game_report_budget.json}）持久化
 * JSON：{@code {"day":"2026-12-23","scope":"<uid>","total":12,"games":{"<appId>":5},"lastAt":...}}；
 * 跨天自动清零、切号（scope 不同）互不影响、文件损坏按空处理。
 * 调用方在请求前 {@link #tryConsume(String, long)}，等待 {@link #delayBefore(String, long)}
 * 后再 {@link #markRequest(String, long)}。纯逻辑类，无 Android / Xposed 依赖，线程安全。
 */
public final class GameReportBudget {

    /** 简易持久化接口；接入方用 FileUtil.readFromFile / write2File 实现。 */
    public interface Store {
        String read();

        void write(String content);
    }

    /** 单个 appId 每日上报上限（保守值：远超正常任务需求，只拦异常重跑）。 */
    public static final int DEFAULT_PER_GAME_DAILY = 40;
    /** 全局每日上报上限（所有游戏合计）。 */
    public static final int DEFAULT_GLOBAL_DAILY = 200;
    /** 两次上报之间的最小间隔。 */
    public static final long DEFAULT_MIN_INTERVAL_MS = 1_200L;

    private final Store store;
    private final String scope;
    private final int perGameDaily;
    private final int globalDaily;
    private final long minIntervalMs;
    private final Map<String, Integer> counts = new LinkedHashMap<>();

    private String dayKey = "";
    private int total;
    private long lastRequestAt;
    private boolean loaded;

    public GameReportBudget(Store store, String scope, long nowMillis) {
        this(store, scope, DEFAULT_PER_GAME_DAILY, DEFAULT_GLOBAL_DAILY, DEFAULT_MIN_INTERVAL_MS, nowMillis);
    }

    public GameReportBudget(Store store, String scope, int perGameDaily, int globalDaily,
                            long minIntervalMs, long nowMillis) {
        this.store = store;
        this.scope = scope == null ? "" : scope.trim();
        this.perGameDaily = Math.max(0, perGameDaily);
        this.globalDaily = Math.max(0, globalDaily);
        this.minIntervalMs = Math.max(0L, minIntervalMs);
        roll(nowMillis);
    }

    /**
     * 对齐业务日：日期变化时清空内存计数并尝试从存储加载当日记录。
     * 每次读写都会先调用（读操作安全，不落盘）。
     */
    public synchronized void roll(long nowMillis) {
        String today = GameClock.todayKey(nowMillis);
        if (loaded && today.equals(dayKey)) {
            return;
        }
        dayKey = today;
        counts.clear();
        total = 0;
        lastRequestAt = 0L;
        loaded = true;
        if (store == null) {
            return;
        }
        try {
            String body = store.read();
            if (body == null || body.trim().isEmpty()) {
                return;
            }
            JSONObject root = new JSONObject(body);
            if (!today.equals(root.optString("day", ""))) {
                return;
            }
            String savedScope = root.optString("scope", "");
            if (!this.scope.isEmpty() && !savedScope.isEmpty() && !this.scope.equals(savedScope)) {
                return;
            }
            total = Math.max(0, root.optInt("total", 0));
            lastRequestAt = Math.max(0L, root.optLong("lastAt", 0L));
            JSONObject games = root.optJSONObject("games");
            if (games != null) {
                Iterator<String> keys = games.keys();
                while (keys.hasNext()) {
                    String k = keys.next();
                    int v = Math.max(0, games.optInt(k, 0));
                    if (k != null && !k.trim().isEmpty() && v > 0) {
                        counts.put(k.trim(), v);
                    }
                }
            }
        } catch (Throwable ignored) {
            counts.clear();
            total = 0;
            lastRequestAt = 0L;
        }
    }

    /** 是否还能为该 appId 上报一次（不消耗）。 */
    public synchronized boolean canConsume(String appId, long nowMillis) {
        if (PerformanceMode.isUnlimitedBudget()) {
            return !norm(appId).isEmpty();
        }
        roll(nowMillis);
        String id = norm(appId);
        if (id.isEmpty()) {
            return false;
        }
        if (globalDaily > 0 && total >= globalDaily) {
            return false;
        }
        int used = used(id);
        return perGameDaily <= 0 || used < perGameDaily;
    }

    /** 消耗一次配额并落盘；额度已满返回 false。 */
    public synchronized boolean tryConsume(String appId, long nowMillis) {
        if (PerformanceMode.isUnlimitedBudget()) {
            return !norm(appId).isEmpty();
        }
        if (!canConsume(appId, nowMillis)) {
            return false;
        }
        String id = norm(appId);
        counts.put(id, used(id) + 1);
        total++;
        persist();
        return true;
    }

    /** 今天该 appId 已用次数。 */
    public synchronized int usedToday(String appId, long nowMillis) {
        roll(nowMillis);
        return used(norm(appId));
    }

    /** 今天该 appId 剩余次数；perGameDaily<=0 表示不限，返回 Integer.MAX_VALUE。 */
    public synchronized int remainingToday(String appId, long nowMillis) {
        roll(nowMillis);
        if (perGameDaily <= 0) {
            return Integer.MAX_VALUE;
        }
        return Math.max(0, perGameDaily - used(norm(appId)));
    }

    /** 距离下一次可请求还需等待的毫秒数（最小间隔）。 */
    public synchronized long delayBefore(String appId, long nowMillis) {
        if (PerformanceMode.isCooldownOff()) {
            return 0L;
        }
        roll(nowMillis);
        if (minIntervalMs <= 0L || lastRequestAt <= 0L) {
            return 0L;
        }
        long elapsed = nowMillis - lastRequestAt;
        if (elapsed < 0L) {
            return minIntervalMs;
        }
        return Math.max(0L, minIntervalMs - elapsed);
    }

    /** 标记一次请求已发生（用于最小间隔），落盘 lastAt。 */
    public synchronized void markRequest(String appId, long nowMillis) {
        roll(nowMillis);
        lastRequestAt = Math.max(0L, nowMillis);
        persist();
    }

    /** 当前业务日总次数（调试/埋点用）。 */
    public synchronized int totalToday(long nowMillis) {
        roll(nowMillis);
        return total;
    }

    /** 一行可读摘要。 */
    public synchronized String debugSummary(long nowMillis) {
        roll(nowMillis);
        return "gameBudget[day=" + dayKey + ",total=" + total + "/" + globalDaily
                + ",games=" + counts + "]";
    }

    private int used(String id) {
        Integer v = counts.get(id);
        return v == null ? 0 : v;
    }

    private void persist() {
        if (store == null) {
            return;
        }
        try {
            JSONObject root = new JSONObject();
            root.put("day", dayKey);
            root.put("scope", scope);
            root.put("total", total);
            root.put("lastAt", lastRequestAt);
            JSONObject games = new JSONObject();
            for (Map.Entry<String, Integer> e : counts.entrySet()) {
                games.put(e.getKey(), e.getValue());
            }
            root.put("games", games);
            store.write(root.toString());
        } catch (Throwable ignored) {
            // 落盘失败只影响跨进程延续，不影响本次内存计数
        }
    }

    private static String norm(String v) {
        return v == null ? "" : v.trim();
    }
}
