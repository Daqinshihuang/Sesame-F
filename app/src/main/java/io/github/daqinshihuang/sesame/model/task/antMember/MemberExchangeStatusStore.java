package io.github.daqinshihuang.sesame.model.task.antMember;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import io.github.daqinshihuang.sesame.ui.settings.WriteResultPolicy;
import io.github.daqinshihuang.sesame.util.FileUtil;
import io.github.daqinshihuang.sesame.util.Log;

/**
 * 会员商品兑换的状态回传存储：按商品保存最近一次结果 + 最近一段兑换记录。
 *
 * <p>本类不做 UI 广播，而是在宿主进程的兑换链路各节点直接落一条「商品级最近结果 + 历史记录」，
 * App 进程的权益列表页读取同一份文件，把「正在提交 / 已兑换 / 失败原因 / 待付款 / 单号后四位」
 * 直接显示在商品卡片与实时记录面板上。
 *
 * <p>跨进程语义：宿主写、App 只读（{@link #reload(String)} 重新读盘）；读写都在本类内同步，
 * 秒杀并发线程可安全调用 {@link #record}。全部状态与方法均为本地数据，不发起网络请求。
 */
public final class MemberExchangeStatusStore {

    public static final String STATE_QUEUED = "queued";
    public static final String STATE_PENDING = "pending";
    public static final String STATE_SUCCESS = "success";
    public static final String STATE_FAILED = "failed";
    public static final String STATE_SKIPPED = "skipped";

    /** 历史记录保留条数。 */
    public static final int MAX_HISTORY = 100;
    /** 每商品只保留最近一条，限制进程内 map 大小。 */
    public static final int MAX_ITEMS = 300;
    /** 同一商品同一状态的重复记录窗口：秒杀连打时避免刷盘与历史刷屏。 */
    public static final long DEDUP_WINDOW_MS = 1_500L;
    /** 非成功状态的落盘节流间隔：成功立即写盘，高频失败最多每 2 秒写一次。 */
    public static final long PERSIST_MIN_INTERVAL_MS = 2_000L;
    /** 订单号在落盘与展示时保留的尾部位数。 */
    public static final int TRADE_NO_TAIL = 4;
    /** 终态失败文案：命中即认为本场已无库存，商品从「有货」筛选中剔除。 */
    private static final String[] SOLD_OUT_HINTS = {"抢光", "抢完", "兑完", "下架", "库存不足", "超出限购"};

    private static final String KEY_LATEST = "latest";
    private static final String KEY_HISTORY = "history";

    private static final Map<String, Status> LATEST = new ConcurrentHashMap<>();
    private static final List<Status> HISTORY = Collections.synchronizedList(new ArrayList<>());
    private static final Object PERSIST_LOCK = new Object();

    private static long lastPersistAt = 0L;
    private static boolean pendingPersist = false;
    private static String currentUserId = "";
    private static volatile String cachedToday = null;
    private static volatile long cachedTodayAt = 0L;

    private MemberExchangeStatusStore() {
    }

    /** 一次兑换结果快照（不可变；用于卡片展示与记录列表）。 */
    public static final class Status {
        public final String benefitId;
        public final String name;
        public final String state;
        public final String message;
        public final String tradeNo;
        /** 业务日 yyyy-MM-dd：卡片只展示当天结果，跨天不误导。 */
        public final String day;
        public final long at;

        public Status(String benefitId, String name, String state, String message, String tradeNo,
                      String day, long at) {
            this.benefitId = benefitId == null ? "" : benefitId;
            this.name = name == null ? "" : name;
            this.state = state == null ? "" : state;
            this.message = message == null ? "" : message;
            this.tradeNo = tradeNo == null ? "" : tradeNo;
            this.day = day == null ? "" : day;
            this.at = at;
        }
    }

    /* ==================== 写入（宿主兑换链路调用） ==================== */

    public static void record(String benefitId, String name, String state, String message, String tradeNo) {
        recordAt(benefitId, name, state, message, tradeNo, System.currentTimeMillis());
    }

    /** 可注入时间的记录入口：供单测验证去重与跨天逻辑。 */
    public static void recordAt(String benefitId, String name, String state, String message, String tradeNo,
                                long now) {
        if (benefitId == null || benefitId.trim().isEmpty()) {
            return;
        }
        String id = benefitId.trim();
        String st = state == null ? "" : state.trim();
        String msg = message == null ? "" : message.trim();
        // 状态文件落在跨进程共享目录：订单号只保留后四位，避免把完整单号暴露在可读目录里
        String no = maskTradeNo(tradeNo == null ? "" : tradeNo.trim());
        String day = dayKey(now);
        Status fresh = new Status(id, name, st, msg, no, day, now);
        synchronized (PERSIST_LOCK) {
            Status previous = LATEST.get(id);
            if (previous != null && isDuplicate(previous, fresh)) {
                return;
            }
            LATEST.put(id, fresh);
            trimLatest();
            HISTORY.add(fresh);
            while (HISTORY.size() > MAX_HISTORY) {
                HISTORY.remove(0);
            }
            persistLocked(STATE_SUCCESS.equals(st));
        }
    }

    /** 同商品同状态同文案且在去重窗口内：视为同一条结果，不重复入历史、不重复写盘。 */
    static boolean isDuplicate(Status previous, Status fresh) {
        if (!previous.state.equals(fresh.state)) {
            return false;
        }
        if (!previous.message.equals(fresh.message)) {
            return false;
        }
        if (!previous.tradeNo.equals(fresh.tradeNo)) {
            return false;
        }
        return fresh.at - previous.at >= 0 && fresh.at - previous.at < DEDUP_WINDOW_MS;
    }

    private static void trimLatest() {
        if (LATEST.size() <= MAX_ITEMS) {
            return;
        }
        List<Status> all = new ArrayList<>(LATEST.values());
        Collections.sort(all, (a, b) -> Long.compare(a.at, b.at));
        int drop = all.size() - MAX_ITEMS;
        for (int i = 0; i < drop; i++) {
            LATEST.remove(all.get(i).benefitId);
        }
    }

    /** 立即落盘尚未写出的状态（例如进程即将退出/整点结束后调用）。 */
    public static void flush() {
        synchronized (PERSIST_LOCK) {
            if (pendingPersist) {
                persistLocked(true);
            }
        }
    }

    private static void persistLocked(boolean force) {
        long now = System.currentTimeMillis();
        if (!force && pendingPersist && now - lastPersistAt < PERSIST_MIN_INTERVAL_MS) {
            return;
        }
        if (!force && now - lastPersistAt < PERSIST_MIN_INTERVAL_MS) {
            pendingPersist = true;
            return;
        }
        pendingPersist = false;
        lastPersistAt = now;
        String userId = "";
        // 优先取宿主当前账号：切号后不能把状态写回上一个账号的文件
        try {
            userId = io.github.daqinshihuang.sesame.util.idMap.UserIdMap.getCurrentUid();
        } catch (Throwable ignored) {
        }
        if (userId == null || userId.isEmpty()) {
            userId = currentUserId;
        }
        if (userId == null || userId.isEmpty()) {
            return;
        }
        String body = serializeSnapshot();
        if (body.isEmpty()) {
            return;
        }
        if (!WriteResultPolicy.isSaved(FileUtil.write2File(body,
                FileUtil.getMemberExchangeStatusFile(userId)))) {
            pendingPersist = true;
            Log.err("MemberExchangeStatusStore", WriteResultPolicy.failedText("会员兑换状态"));
        }
    }

    /* ==================== 读取（宿主与 App 权益页） ==================== */

    /** 从磁盘重新读取当前账号的状态文件；App 进程轮询时调用。 */
    public static void reload(String userId) {
        if (userId == null) {
            userId = "";
        }
        synchronized (PERSIST_LOCK) {
            currentUserId = userId;
            String raw = FileUtil.readFromFile(FileUtil.getMemberExchangeStatusFile(userId));
            restoreLocked(raw);
            pendingPersist = false;
        }
    }

    /** 已知当前账号时重新载入。 */
    public static void load(String userId) {
        reload(userId);
    }

    /** 每商品最近一条结果（按商品 id）。 */
    public static Map<String, Status> latestMap() {
        synchronized (PERSIST_LOCK) {
            return Collections.unmodifiableMap(new LinkedHashMap<>(LATEST));
        }
    }

    public static Status latest(String benefitId) {
        if (benefitId == null || benefitId.isEmpty()) {
            return null;
        }
        return LATEST.get(benefitId);
    }

    /** 最近记录：最新在前，最多 limit 条。 */
    public static List<Status> recent(int limit) {
        synchronized (PERSIST_LOCK) {
            int size = HISTORY.size();
            int n = Math.max(0, Math.min(limit, size));
            List<Status> out = new ArrayList<>(n);
            for (int i = size - 1; i >= size - n && i >= 0; i--) {
                out.add(HISTORY.get(i));
            }
            return out;
        }
    }

    public static boolean isSuccessToday(Status status) {
        return status != null && STATE_SUCCESS.equals(status.state)
                && todayKey().equals(status.day);
    }

    /**
     * 商品今天是否还有货可兑。
     *
     * <p>已兑换、或最近一次结果是「抢光 / 下架 / 超限」这类终态，就算没货；
     * 其余情况（包括还没有任何记录）一律先按有货处理，避免把没打过的商品提前隐藏。
     */
    public static boolean looksAvailable(Status status) {
        if (status == null || !todayKey().equals(status.day)) {
            return true;
        }
        if (STATE_SUCCESS.equals(status.state)) {
            return false;
        }
        if (!STATE_FAILED.equals(status.state)) {
            return true;
        }
        String message = status.message == null ? "" : status.message;
        for (String hint : SOLD_OUT_HINTS) {
            if (message.contains(hint)) {
                return false;
            }
        }
        return true;
    }

    /** 清空内存（不删除磁盘文件）：单测与收尾清理使用。 */
    public static void clear() {
        synchronized (PERSIST_LOCK) {
            LATEST.clear();
            HISTORY.clear();
            lastPersistAt = 0L;
            pendingPersist = false;
            currentUserId = "";
        }
    }

    /* ==================== 纯逻辑：订单号 / 文案 / 序列化 ==================== */

    /** 从兑换回包里提取订单号；无订单号返回空串（与 {@code hasOrderEvidence} 字段保持一致）。 */
    public static String extractTradeNo(JSONObject jo) {
        if (jo == null) {
            return "";
        }
        for (String key : new String[]{"orderId", "bizOrderNo", "tradeNo", "orderNo", "bizNo"}) {
            String value = jo.optString(key, "");
            if (!value.isEmpty() && !"0".equals(value)) {
                return value;
            }
        }
        // 与 hasOrderEvidence 保持同一组扩展字段，避免核实到了订单却拿不到单号
        for (String key : new String[]{"subOrderId", "orderIdStr", "exchangeOrderId"}) {
            String value = jo.optString(key, "");
            if (!value.isEmpty() && !"0".equals(value)) {
                return value;
            }
        }
        JSONObject data = jo.optJSONObject("data");
        if (data != null) {
            String nested = extractTradeNo(data);
            if (!nested.isEmpty()) {
                return nested;
            }
        }
        JSONObject result = jo.optJSONObject("result");
        if (result != null) {
            return extractTradeNo(result);
        }
        return "";
    }

    /** 订单号脱敏：跨进程共享目录里只保留后四位，卡片与记录列表也用它。 */
    public static String maskTradeNo(String tradeNo) {
        String value = tradeNo == null ? "" : tradeNo.trim();
        if (value.isEmpty()) {
            return "";
        }
        if (value.length() <= TRADE_NO_TAIL) {
            return value;
        }
        return "…" + value.substring(value.length() - TRADE_NO_TAIL);
    }

    /** 状态中文名。 */
    public static String stateText(String state) {
        if (state == null) {
            return "";
        }
        switch (state) {
            case STATE_SUCCESS:
                return "成功";
            case STATE_FAILED:
                return "失败";
            case STATE_PENDING:
                return "待付款";
            case STATE_QUEUED:
                return "提交中";
            case STATE_SKIPPED:
                return "跳过";
            default:
                return state;
        }
    }

    /** 卡片上的今日状态文案；非当天或空状态返回空串（卡片不展示旧结果，避免误导）。 */
    public static String describeToday(Status status) {
        if (status == null) {
            return "";
        }
        if (!todayKey().equals(status.day)) {
            return "";
        }
        String time = timeText(status.at);
        switch (status.state) {
            case STATE_SUCCESS: {
                StringBuilder sb = new StringBuilder("今日已兑换");
                if (!time.isEmpty()) {
                    sb.append(' ').append(time);
                }
                if (!status.tradeNo.isEmpty()) {
                    sb.append(" · 单号").append(status.tradeNo);
                }
                return sb.toString();
            }
            case STATE_FAILED:
                return "兑换失败" + (status.message.isEmpty() ? "" : "：" + status.message)
                        + (time.isEmpty() ? "" : " · " + time);
            case STATE_PENDING:
                return "待付款" + (status.message.isEmpty() ? "" : "：" + status.message);
            case STATE_QUEUED:
                return "提交兑换中…";
            case STATE_SKIPPED:
                return status.message.isEmpty() ? "已跳过" : "跳过：" + status.message;
            default:
                return status.message;
        }
    }

    /** 记录列表里的一行文案：日期时间 + 商品 + 结果 + 原因/单号。 */
    public static String describeRecord(Status status) {
        if (status == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        sb.append(dateTimeText(status.at)).append(' ');
        if (!status.name.isEmpty()) {
            sb.append(status.name).append(" · ");
        }
        sb.append(stateText(status.state));
        if (!status.message.isEmpty()) {
            sb.append("：").append(status.message);
        }
        if (!status.tradeNo.isEmpty()) {
            sb.append(" · 单号").append(status.tradeNo);
        }
        return sb.toString();
    }

    public static String dayKey(long millis) {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(new Date(millis));
    }

    /** 当天日期键按分钟缓存：商品列表滚动重组时每个卡片都会查「是否今天」，避免反复创建格式化器。 */
    private static String todayKey() {
        long now = System.currentTimeMillis();
        String key = cachedToday;
        if (key != null && now - cachedTodayAt < 60_000L) {
            return key;
        }
        key = dayKey(now);
        cachedToday = key;
        cachedTodayAt = now;
        return key;
    }

    public static String timeText(long millis) {
        return new SimpleDateFormat("HH:mm", Locale.ROOT).format(new Date(millis));
    }

    public static String dateTimeText(long millis) {
        return new SimpleDateFormat("MM-dd HH:mm", Locale.ROOT).format(new Date(millis));
    }

    /** 序列化为跨进程 JSON；纯函数，便于单测。 */
    public static String serializeSnapshot() {
        synchronized (PERSIST_LOCK) {
            return serialize(LATEST, HISTORY);
        }
    }

    public static String serialize(Map<String, Status> latest, List<Status> history) {
        try {
            JSONObject root = new JSONObject();
            JSONObject latestObj = new JSONObject();
            if (latest != null) {
                for (Status s : latest.values()) {
                    if (s == null) {
                        continue;
                    }
                    latestObj.put(s.benefitId, toJson(s, false));
                }
            }
            JSONArray arr = new JSONArray();
            if (history != null) {
                synchronized (history) {
                    for (Status s : history) {
                        if (s != null) {
                            arr.put(toJson(s, true));
                        }
                    }
                }
            }
            root.put(KEY_LATEST, latestObj);
            root.put(KEY_HISTORY, arr);
            return root.toString();
        } catch (Throwable t) {
            Log.err("MemberExchangeStatusStore", "serialize err:", t);
            return "";
        }
    }

    private static JSONObject toJson(Status s, boolean withId) {
        JSONObject o = new JSONObject();
        try {
            if (withId) {
                o.put("benefitId", s.benefitId);
            }
            o.put("name", s.name);
            o.put("state", s.state);
            o.put("message", s.message);
            o.put("tradeNo", s.tradeNo);
            o.put("day", s.day);
            o.put("at", s.at);
        } catch (Throwable ignored) {
        }
        return o;
    }

    /** 从 JSON 恢复内存；非法输入按空处理（不抛到调用链）。 */
    public static void restoreSnapshot(String raw) {
        synchronized (PERSIST_LOCK) {
            restoreLocked(raw);
        }
    }

    private static void restoreLocked(String raw) {
        LATEST.clear();
        HISTORY.clear();
        if (raw == null || raw.trim().isEmpty()) {
            return;
        }
        try {
            JSONObject root = new JSONObject(raw.trim());
            JSONObject latestObj = root.optJSONObject(KEY_LATEST);
            if (latestObj != null) {
                java.util.Iterator<String> keys = latestObj.keys();
                while (keys.hasNext()) {
                    String id = keys.next();
                    JSONObject o = latestObj.optJSONObject(id);
                    if (o != null) {
                        Status s = fromJson(o, id);
                        if (s != null) {
                            LATEST.put(id, s);
                        }
                    }
                }
            }
            JSONArray arr = root.optJSONArray(KEY_HISTORY);
            if (arr != null) {
                int start = Math.max(0, arr.length() - MAX_HISTORY);
                for (int i = start; i < arr.length(); i++) {
                    JSONObject o = arr.optJSONObject(i);
                    if (o != null) {
                        Status s = fromJson(o, o.optString("benefitId", ""));
                        if (s != null) {
                            HISTORY.add(s);
                        }
                    }
                }
            }
        } catch (Throwable t) {
            Log.err("MemberExchangeStatusStore", "restore err:", t);
        }
    }

    private static Status fromJson(JSONObject o, String fallbackId) {
        if (o == null) {
            return null;
        }
        String id = o.optString("benefitId", "");
        if (id.isEmpty()) {
            id = fallbackId == null ? "" : fallbackId;
        }
        if (id.isEmpty()) {
            return null;
        }
        return new Status(id, o.optString("name", ""), o.optString("state", ""),
                o.optString("message", ""), o.optString("tradeNo", ""),
                o.optString("day", ""), o.optLong("at", 0L));
    }
}
