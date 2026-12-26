package io.github.daqinshihuang.sesame.model.task.protectEcology;

import org.json.JSONObject;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

import io.github.daqinshihuang.sesame.data.PerformanceMode;

/**
 * 保护生态「每日保护次数」配额存储：按账号 + 业务日（北京时间）落盘，跨入口共享。
 *
 * <p>现状问题：
 * <ul>
 *   <li>保护地次数走 {@code Status.canExchangeReserveToday / exchangeReserveToday}：
 *       跨天由 Status 的本地时区判定（见 {@link ProtectClock}），改手机时区会错位；</li>
 *   <li>{@code protectReserve()} 与 {@code protectReserveMinNum()} 两条入口各自循环，
 *       {@code protectReserveMinNum} 根本不查今日已保护次数，同一项目同一轮可能被两条路径重复推进；</li>
 *   <li>次数与全仓库 45KB 的 {@code status.json} 混存，每次 +1 都整体重写。</li>
 * </ul>
 *
 * <p>本类把「作用域 + 项目 id → 当日次数」单独存一份 JSON（按 uid 分文件），键使用
 * {@link ProtectClock#todayKey(long)} 的 yyyy-MM-dd：业务日一变整体清零；账号不匹配的旧文件不继承。
 * 读写由调用方注入 {@link Persister}，不依赖 Android / FileUtil，可独立单测。
 *
 * <p>纯逻辑类，无 Android / Xposed 依赖。
 */
public final class ProtectDailyQuota {

    /** 作用域：保护地（样例：{@code RESERVE} / {@code BEACH} / {@code TREE} / {@code ANIMAL}）。 */
    public static final String SCOPE_RESERVE = "RESERVE";
    public static final String SCOPE_BEACH = "BEACH";
    public static final String SCOPE_TREE = "TREE";
    public static final String SCOPE_ANIMAL = "ANIMAL";
    public static final String SCOPE_CARBON = "CARBON";
    public static final String SCOPE_PK = "PK";

    /** 最小持久化载体：把整份 JSON 串读写到任意介质（文件/内存）。 */
    public interface Persister {
        String read();

        void write(String json);
    }

    private final String uid;
    private final Persister persister;
    private final Map<String, Integer> counts = new LinkedHashMap<>();
    private String dayKey;

    public ProtectDailyQuota(String uid, long nowMillis, Persister persister) {
        this.uid = norm(uid, "default");
        this.persister = persister;
        this.dayKey = ProtectClock.todayKey(nowMillis);
        load(nowMillis);
    }

    private void load(long nowMillis) {
        if (persister == null) {
            return;
        }
        try {
            String json = persister.read();
            if (json == null || json.isEmpty()) {
                return;
            }
            JSONObject root = new JSONObject(json);
            String storedUid = root.optString("uid", "");
            if (!storedUid.isEmpty() && !storedUid.equals(uid)) {
                // 账号不匹配（文件串号）：不继承别人的次数
                return;
            }
            String storedDay = root.optString("day", "");
            String today = ProtectClock.todayKey(nowMillis);
            if (!today.equals(storedDay)) {
                // 旧日期：跨天清零，等下次 record 时落盘覆盖
                dayKey = today;
                counts.clear();
                return;
            }
            dayKey = storedDay;
            JSONObject obj = root.optJSONObject("counts");
            if (obj != null) {
                for (Iterator<String> it = obj.keys(); it.hasNext(); ) {
                    String k = it.next();
                    int v = obj.optInt(k, 0);
                    if (v > 0) {
                        counts.put(k, v);
                    }
                }
            }
        } catch (Throwable ignored) {
            // 坏文件不阻断主流程，按空配额开始
        }
    }

    private void save() {
        if (persister == null) {
            return;
        }
        try {
            JSONObject root = new JSONObject();
            root.put("uid", uid);
            root.put("day", dayKey);
            JSONObject obj = new JSONObject();
            for (Map.Entry<String, Integer> e : counts.entrySet()) {
                obj.put(e.getKey(), e.getValue());
            }
            root.put("counts", obj);
            persister.write(root.toString());
        } catch (Throwable ignored) {
        }
    }

    private static String norm(String s, String fallback) {
        if (s == null) {
            return fallback;
        }
        String t = s.trim();
        return t.isEmpty() ? fallback : t;
    }

    private static String key(String scope, String id) {
        return norm(scope, "default") + ":" + norm(id, "0");
    }

    /** 若业务日已变化则清零并落盘，返回是否发生了跨天。 */
    public synchronized boolean rollIfNeeded(long nowMillis) {
        String today = ProtectClock.todayKey(nowMillis);
        if (today.equals(dayKey)) {
            return false;
        }
        dayKey = today;
        counts.clear();
        save();
        return true;
    }

    public synchronized String dayKey() {
        return dayKey;
    }

    public synchronized String uid() {
        return uid;
    }

    /** 某作用域 + 项目当日已记录次数（先对齐日界）。 */
    public synchronized int count(String scope, String id, long nowMillis) {
        rollIfNeeded(nowMillis);
        Integer v = counts.get(key(scope, id));
        return v == null ? 0 : v;
    }

    /** 当日还能做几次（limit <= 0 视为不可做）。 */
    public synchronized int remaining(String scope, String id, int limit, long nowMillis) {
        if (PerformanceMode.isUnlimitedBudget()) {
            return Integer.MAX_VALUE;
        }
        if (limit <= 0) {
            return 0;
        }
        return Math.max(0, limit - count(scope, id, nowMillis));
    }

    /** 是否还可执行：count < limit（limit <= 0 一律 false）。 */
    public synchronized boolean canDo(String scope, String id, int limit, long nowMillis) {
        return PerformanceMode.isUnlimitedBudget()
                || (limit > 0 && count(scope, id, nowMillis) < limit);
    }

    /** 记一次（+1）并落盘，返回记录后的当日次数。 */
    public synchronized int record(String scope, String id, long nowMillis) {
        return record(scope, id, 1, nowMillis);
    }

    /** 记 delta 次（负数忽略）并落盘，返回记录后的当日次数。 */
    public synchronized int record(String scope, String id, int delta, long nowMillis) {
        rollIfNeeded(nowMillis);
        if (delta <= 0) {
            Integer v = counts.get(key(scope, id));
            return v == null ? 0 : v;
        }
        String k = key(scope, id);
        Integer old = counts.get(k);
        int next = (old == null ? 0 : old) + delta;
        counts.put(k, next);
        save();
        return next;
    }

    /** 清空当前日计数（发版/手动重置用，同时落盘）。 */
    public synchronized void clear(long nowMillis) {
        rollIfNeeded(nowMillis);
        counts.clear();
        save();
    }
}
