package io.github.daqinshihuang.sesame.model.task.antDodo;

import org.json.JSONObject;

import java.util.LinkedHashMap;
import java.util.Map;

import io.github.daqinshihuang.sesame.data.PerformanceMode;

/**
 * 神奇物种「赠送卡片」每日预算：按账号 + 业务日落盘，限制每日赠卡总量与单个好友上限。
 *
 * <p>现状问题（AntDodo.java）：
 * <ul>
 *   <li>{@code giftToFriend(bookId, targetUserId)} 对图鉴里每只满足星级条件的动物
 *       {@code for (j < count)} 逐张赠送，<b>没有每日总预算</b>：重复卡多时一轮可发几十~上百次
 *       {@code social} 请求，触发风控；</li>
 *   <li>没有单好友上限，所有卡都往列表里第一个好友塞；</li>
 *   <li>已赠数量只在**进程内本轮**有效，杀进程重置后重跑又会从头送。</li>
 * </ul>
 *
 * <p>本类通过 {@link Store}（由接入方用 FileUtil 落盘到账号配置目录）持久化，
 * key 含业务日 + uid，跨天自动失效、切号互不影响；调用方在每次赠送前
 * {@link #canGift(String, long)}、成功后 {@link #markGift(String, long)}。
 *
 * <p>纯逻辑类，无 Android / Xposed 依赖，线程安全。
 */
public final class DodoGiftBudget {

    /** 简易持久化接口；接入方用 FileUtil.readFromFile / write2File 实现。 */
    public interface Store {
        String read();

        void write(String content);
    }

    /** 默认每日赠卡总上限。 */
    public static final int DEFAULT_DAILY_LIMIT = 20;
    /** 默认单个好友每日上限。 */
    public static final int DEFAULT_PER_TARGET_LIMIT = 10;

    private final Store store;
    private final String uid;
    private final int dailyLimit;
    private final int perTargetLimit;

    private String dayKey = "";
    private int total;
    private final Map<String, Integer> byTarget = new LinkedHashMap<>();
    private boolean loaded;

    public DodoGiftBudget(Store store, String uid, long nowMillis) {
        this(store, uid, DEFAULT_DAILY_LIMIT, DEFAULT_PER_TARGET_LIMIT, nowMillis);
    }

    public DodoGiftBudget(Store store, String uid, int dailyLimit, int perTargetLimit, long nowMillis) {
        this.store = store;
        this.uid = uid == null ? "" : uid;
        this.dailyLimit = Math.max(0, dailyLimit);
        this.perTargetLimit = Math.max(0, perTargetLimit);
        roll(nowMillis);
    }

    /**
     * 对齐业务日/账号：日期或 uid 变化时清空内存状态，并尝试从存储加载当日记录。
     * 每天第一次调用都会触发（读操作调用也安全，不落盘）。
     */
    public synchronized void roll(long nowMillis) {
        String today = DodoClock.todayKey(nowMillis);
        if (loaded && today.equals(dayKey)) {
            return;
        }
        dayKey = today;
        total = 0;
        byTarget.clear();
        loaded = true;
        if (store == null) {
            return;
        }
        try {
            String raw = store.read();
            if (raw == null || raw.trim().isEmpty()) {
                return;
            }
            JSONObject jo = new JSONObject(raw);
            if (!today.equals(jo.optString("day", "")) || !uid.equals(jo.optString("uid", ""))) {
                return;
            }
            total = Math.max(0, jo.optInt("total", 0));
            JSONObject targets = jo.optJSONObject("byTarget");
            if (targets != null) {
                for (java.util.Iterator<String> it = targets.keys(); it.hasNext(); ) {
                    String k = it.next();
                    int v = Math.max(0, targets.optInt(k, 0));
                    if (!k.isEmpty() && v > 0) {
                        byTarget.put(k, v);
                    }
                }
            }
        } catch (Throwable ignored) {
            // 损坏/旧格式一律按空预算处理，下次落盘覆盖
            total = 0;
            byTarget.clear();
        }
    }

    /** 今天是否还能给该好友赠送（未达每日总量与单好友上限）。 */
    public synchronized boolean canGift(String targetUserId, long nowMillis) {
        roll(nowMillis);
        if (targetUserId == null || targetUserId.trim().isEmpty()) {
            return false;
        }
        if (PerformanceMode.isUnlimitedBudget()) {
            return true;
        }
        if (total >= dailyLimit) {
            return false;
        }
        return targetCount(targetUserId) < perTargetLimit;
    }

    /** 登记一次成功赠送并落盘；超出预算返回 false 且不计数。 */
    public synchronized boolean markGift(String targetUserId, long nowMillis) {
        if (PerformanceMode.isUnlimitedBudget()) {
            return targetUserId != null && !targetUserId.trim().isEmpty();
        }
        roll(nowMillis);
        if (!canGift(targetUserId, nowMillis)) {
            return false;
        }
        String target = targetUserId.trim();
        total++;
        byTarget.put(target, targetCount(target) + 1);
        persist();
        return true;
    }

    public synchronized int totalToday(long nowMillis) {
        roll(nowMillis);
        return total;
    }

    public synchronized int targetCountToday(String targetUserId, long nowMillis) {
        roll(nowMillis);
        return targetCount(targetUserId);
    }

    public synchronized int remainingToday(long nowMillis) {
        roll(nowMillis);
        return Math.max(0, dailyLimit - total);
    }

    private int targetCount(String targetUserId) {
        if (targetUserId == null) {
            return 0;
        }
        Integer v = byTarget.get(targetUserId.trim());
        return v == null ? 0 : v;
    }

    private void persist() {
        if (store == null) {
            return;
        }
        try {
            JSONObject jo = new JSONObject();
            jo.put("day", dayKey);
            jo.put("uid", uid);
            jo.put("total", total);
            JSONObject targets = new JSONObject();
            for (Map.Entry<String, Integer> e : byTarget.entrySet()) {
                targets.put(e.getKey(), e.getValue());
            }
            jo.put("byTarget", targets);
            store.write(jo.toString());
        } catch (Throwable ignored) {
            // 落盘失败不影响本轮计数（内存已累计），下次成功写入时覆盖
        }
    }

    public synchronized int dailyLimit() {
        return dailyLimit;
    }

    public synchronized int perTargetLimit() {
        return perTargetLimit;
    }

    public synchronized String dayKey() {
        return dayKey;
    }

    public synchronized String uid() {
        return uid;
    }
}
