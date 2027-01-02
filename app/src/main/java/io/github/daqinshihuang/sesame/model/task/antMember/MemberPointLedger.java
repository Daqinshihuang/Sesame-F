package io.github.daqinshihuang.sesame.model.task.antMember;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

import io.github.daqinshihuang.sesame.util.FileUtil;
import io.github.daqinshihuang.sesame.util.Log;
import io.github.daqinshihuang.sesame.util.idMap.UserIdMap;

/**
 * 会员积分流水与余额同步（移植自参考版）。
 * <p>按账号把每日获得/使用积分与当前积分余额写入
 * {@code config/<uid>/member_point_daily_statistics.json}，供主题首页「会员积分 / 当前总积分」读取。
 * 数据只读支付宝会员 RPC；同步失败保留上次结果，不影响任务主流程。
 */
public final class MemberPointLedger {
    private static final String TAG = MemberPointLedger.class.getSimpleName();
    private static final String RPC_POINT_INFO = "com.alipay.alipaymember.biz.rpc.member.h5.queryMemberInfo";
    private static final String RPC_POINT_RECORD = "com.alipay.alipaymember.biz.rpc.member.h5.queryPointRecordV2";
    private static final long COOLDOWN_MS = 30L * 60L * 1000L;
    private static final int MAX_PAGES = 24;
    private static final int PAGE_SIZE = 20;
    private static final TimeZone ZONE = TimeZone.getTimeZone("Asia/Shanghai");

    private static final AtomicBoolean RUNNING = new AtomicBoolean(false);
    private static final ConcurrentHashMap<String, Long> LAST_SYNC = new ConcurrentHashMap<>();
    /** 宿主查到最新余额后回写账本的最小间隔：避免手动兑换/秒杀连点反复写盘。 */
    private static final long BALANCE_WRITE_MIN_INTERVAL_MS = 10_000L;
    private static final ConcurrentHashMap<String, Long> LAST_BALANCE_WRITE = new ConcurrentHashMap<>();
    private static final Object WRITE_LOCK = new Object();

    private MemberPointLedger() {
    }

    /**
     * 读取账本里缓存的当前积分余额；没有或非法返回 -1。
     *
     * <p>权益页与手动兑换都优先用它，避免为了拿一个余额基线再多发一次 RPC
     * （原来一次手动点击最多会变成「前置余额 + 兑换 + 回查余额」3 次请求）。
     */
    public static int cachedBalance(String userId) {
        if (userId == null || userId.isEmpty()) {
            return -1;
        }
        try {
            JSONObject root = read(userId);
            if (root == null || !root.has("pointBalance")) {
                return -1;
            }
            int value = root.optInt("pointBalance", -1);
            return value >= 0 ? value : -1;
        } catch (Throwable t) {
            return -1;
        }
    }

    /**
     * 宿主侧查到最新余额后回写账本（供权益页与统计页即时读取）。
     * 10 秒内重复调用只保留第一次，避免连点兑换时频繁写盘。
     */
    public static void updateBalance(String userId, int balance) {
        if (userId == null || userId.isEmpty() || balance < 0) {
            return;
        }
        long now = System.currentTimeMillis();
        Long last = LAST_BALANCE_WRITE.get(userId);
        if (last != null && now >= last && now - last < BALANCE_WRITE_MIN_INTERVAL_MS) {
            return;
        }
        LAST_BALANCE_WRITE.put(userId, now);
        synchronized (WRITE_LOCK) {
            try {
                JSONObject root = read(userId);
                root.put("pointBalance", balance);
                root.put("pointBalanceUpdatedAt", now);
                write(userId, root);
            } catch (Throwable t) {
                Log.debug(TAG + " updateBalance failed: " + t);
            }
        }
    }

    private static String dateKey(long millis) {
        SimpleDateFormat fmt = new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT);
        fmt.setTimeZone(ZONE);
        return fmt.format(new Date(millis));
    }

    public static JSONObject read(String userId) {
        try {
            File file = FileUtil.getMemberPointStatsFile(userId);
            if (file == null || !file.isFile()) return new JSONObject();
            String text = FileUtil.readFromFile(file);
            if (text == null || text.trim().isEmpty()) return new JSONObject();
            return new JSONObject(text);
        } catch (Throwable t) {
            Log.debug(TAG + " read failed: " + t);
            return new JSONObject();
        }
    }

    private static boolean write(String userId, JSONObject root) {
        try {
            File file = FileUtil.getMemberPointStatsFile(userId);
            if (file == null) return false;
            return FileUtil.write2File(root.toString(), file);
        } catch (Throwable t) {
            Log.debug(TAG + " write failed: " + t);
            return false;
        }
    }

    public static void requestSync(boolean force) {
        // 状态探活可能连续到来，先在调用侧挡掉冷却与执行中的请求，避免每次空建一个线程。
        if (RUNNING.get()) return;
        String userId = UserIdMap.getCurrentUid();
        if (!force && isCoolingDown(userId)) return;
        new Thread(() -> sync(force), "Sesame-MemberPoints").start();
    }

    private static boolean isCoolingDown(String userId) {
        if (userId == null || userId.isEmpty()) return false;
        long now = System.currentTimeMillis();
        Long last = LAST_SYNC.get(userId);
        return last != null && now >= last && now - last < COOLDOWN_MS
                && dateKey(now).equals(dateKey(last));
    }

    public static void sync(boolean force) {
        if (!RUNNING.compareAndSet(false, true)) return;
        try {
            MemberPointLedgerRequestGate.beginDay();
            String userId = UserIdMap.getCurrentUid();
            if (userId == null || userId.isEmpty()) return;
            if (!force && isCoolingDown(userId)) return;
            long now = System.currentTimeMillis();
            JSONObject root = read(userId);
            boolean balanceSynced = syncBalance(userId, root, now);
            boolean ledgerSynced = syncLedger(userId, root, now);
            if (balanceSynced && ledgerSynced) {
                LAST_SYNC.put(userId, now);
            } else {
                // 冷启动/RPC 未就绪时不能进入 30 分钟冷却，否则首页会一直显示“—”。
                LAST_SYNC.remove(userId);
            }
        } catch (Throwable t) {
            Log.debug(TAG + " sync failed: " + t);
        } finally {
            RUNNING.set(false);
        }
    }

    private static boolean syncBalance(String userId, JSONObject root, long now) {
        if (MemberPointLedgerRequestGate.isStopped()) return false;
        try {
            String raw = MemberPointLedgerRpcCall.call(RPC_POINT_INFO,
                    "[{\"needExpirePoint\":false,\"needGrade\":false,\"needPoint\":true,"
                            + "\"sourcePassMap\":{\"innerSource\":\"\",\"source\":\"ch_appcenter__chsub_9patch\",\"unid\":\"\"}}]",
                    "pointInfo", 2);
            if (raw == null || raw.trim().isEmpty()) return false;
            JSONObject resp = new JSONObject(raw);
            if (!resp.optBoolean("success", true)) return false;
            JSONObject data = resp.optJSONObject("data");
            Object balance = resp.has("pointBalance") ? resp.opt("pointBalance")
                    : (data == null ? null : data.opt("pointBalance"));
            if (balance == null || balance == JSONObject.NULL) return false;
            long value = Long.parseLong(String.valueOf(balance));
            if (value < 0) return false;
            root.put("pointBalance", value);
            root.put("pointBalanceUpdatedAt", now);
            return write(userId, root);
        } catch (Throwable t) {
            Log.debug(TAG + " balance sync failed: " + t);
            return false;
        }
    }

    private static boolean syncLedger(String userId, JSONObject root, long now) {
        if (MemberPointLedgerRequestGate.isStopped()) return false;
        try {
            String today = dateKey(now);
            String start = dateKey(now - 6L * 24L * 60L * 60L * 1000L);
            long updatedAt = root.optLong("updatedAt", 0L);
            if (updatedAt > 0) {
                String updatedDate = dateKey(updatedAt);
                if (updatedDate.compareTo(start) > 0) start = updatedDate;
            }
            HashMap<String, long[]> totals = new HashMap<>();
            boolean incomeSynced = fetchDirection(userId, 1, "flowinSinceId", "PT_RECORD_IN", start, today, totals);
            boolean expenseSynced = fetchDirection(userId, 2, "flowoutSinceId", "PT_RECORD_OUT", start, today, totals);
            if (!incomeSynced || !expenseSynced) return false;
            if (totals.isEmpty()) return true;
            JSONObject days = root.optJSONObject("days");
            if (days == null) {
                days = new JSONObject();
                root.put("days", days);
            }
            for (Map.Entry<String, long[]> entry : totals.entrySet()) {
                JSONObject day = new JSONObject();
                day.put("earned", entry.getValue()[0]);
                day.put("used", entry.getValue()[1]);
                days.put(entry.getKey(), day);
            }
            root.put("days", days);
            root.put("updatedAt", now);
            return write(userId, root);
        } catch (Throwable t) {
            Log.debug(TAG + " ledger sync failed: " + t);
            return false;
        }
    }

    private static boolean fetchDirection(String userId, int type, String sinceKey,
                                          String expectedRecordType, String startDate, String today,
                                          HashMap<String, long[]> totals) {
        try {
            long sinceId = 0L;
            HashSet<Long> seen = new HashSet<>();
            for (int page = 1; page <= MAX_PAGES; page++) {
                if (MemberPointLedgerRequestGate.isStopped()) return false;
                JSONObject body = new JSONObject();
                body.put("type", type);
                body.put("init", sinceId == 0L);
                body.put("pageSize", PAGE_SIZE);
                body.put(sinceKey, sinceId);
                JSONObject pass = new JSONObject();
                pass.put("innerSource", "");
                pass.put("source", "ch_appcenter__chsub_9patch");
                pass.put("unid", "");
                body.put("sourcePassMap", pass);
                String raw = MemberPointLedgerRpcCall.call(RPC_POINT_RECORD,
                        new JSONArray().put(body).toString(), "pointRecord|" + type + "|" + page, 2);
                if (raw == null || raw.trim().isEmpty()) return false;
                JSONObject resp = new JSONObject(raw);
                if (!resp.optBoolean("success", true)) return false;
                JSONArray summaries = resp.optJSONArray("summaries");
                if (summaries == null) {
                    JSONObject data = resp.optJSONObject("data");
                    summaries = data == null ? null : data.optJSONArray("summaries");
                }
                if (summaries == null) return false;
                long maxId = sinceId;
                int taken = 0;
                for (int i = 0; i < summaries.length(); i++) {
                    JSONObject sum = summaries.optJSONObject(i);
                    if (sum == null) continue;
                    JSONArray details = sum.optJSONArray("details");
                    if (details == null) continue;
                    for (int j = 0; j < details.length(); j++) {
                        JSONObject item = details.optJSONObject(j);
                        if (item == null) continue;
                        String date = item.optString("date", "");
                        String dateTime = item.optString("datetime", "");
                        if (!date.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}") || !dateTime.startsWith(date + " ")) continue;
                        if (date.compareTo(startDate) < 0 || date.compareTo(today) > 0) continue;
                        long id;
                        try { id = Long.parseLong(item.optString("id", "0")); } catch (Throwable t) { continue; }
                        if (id <= 0 || !seen.add(id)) continue;
                        if (!expectedRecordType.equals(item.optString("recordType", ""))) continue;
                        long point;
                        try { point = Long.parseLong(item.optString("point", "0")); } catch (Throwable t) { continue; }
                        if (type == 1) {
                            if (point < 0) continue;
                        } else {
                            if (point > 0) continue;
                        }
                        long[] total = totals.get(date);
                        if (total == null) {
                            total = new long[]{0L, 0L};
                            totals.put(date, total);
                        }
                        if (type == 1) total[0] += point; else total[1] -= point;
                        if (id > maxId) maxId = id;
                        taken++;
                    }
                }
                if (taken == 0 || maxId <= sinceId) break;
                sinceId = maxId;
            }
            return true;
        } catch (Throwable t) {
            Log.debug(TAG + " fetch direction failed: " + t);
            return false;
        }
    }
}
