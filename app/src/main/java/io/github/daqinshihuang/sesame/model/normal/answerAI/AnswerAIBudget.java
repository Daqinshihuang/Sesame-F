package io.github.daqinshihuang.sesame.model.normal.answerAI;

import org.json.JSONObject;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

import io.github.daqinshihuang.sesame.data.PerformanceMode;

/**
 * 「AI答」每日调用预算与请求间隔：按北京业务日落盘限制 AI / 百度 / 命令解释的每日次数，
 * 并给 AI/百度通道加最小间隔，避免答题重试与多任务并发把额度打满或触发上游限流。
 *
 * <p>现状问题（answerAI/ 模块）：
 * <ul>
 *   <li>{@link AnswerAI#getAnswer(String, List)}、{@link AnswerAI#ask(String)}、
 *       {@link AnswerAI#executeCommandByAI} 没有任何次数上限：同一题目每次失败都重新请求，
 *       答题任务重试/切号/重启进程后额度从头再来，AI 接口按 token 计费会被无形放大；</li>
 *   <li>百度兜底同样无上限、无间隔，连续失败时会高频撞百度风控（返回安全验证页）；</li>
 *   <li>三个答题任务（新村/庄园/海洋/运动）几乎同时调用，固定 0 间隔并发打 AI，容易触发 429。</li>
 * </ul>
 *
 * <p>通过 {@link Store} 持久化（接入方用 FileUtil 写到
 * {@code answer_ai_budget.json}），JSON 含业务日 + 作用域（uid/全局）+ counts；
 * 跨天自动清零、作用域不匹配时忽略旧数据、损坏按空预算。纯逻辑，无 Android 依赖，线程安全。
 */
public final class AnswerAIBudget {

    /** 简易持久化接口；接入方用 FileUtil.readFromFile / write2File 实现。 */
    public interface Store {
        String read();

        void write(String content);
    }

    /** 自定义（OpenAI 兼容）AI 答题/问答调用。 */
    public static final String CAT_AI_CUSTOM = "ai.custom";
    /** 通义千问调用。 */
    public static final String CAT_AI_TONGYI = "ai.tongyi";
    /** Gemini 调用。 */
    public static final String CAT_AI_GEMINI = "ai.gemini";
    /** 百度搜索兜底请求。 */
    public static final String CAT_BAIDU = "baidu";
    /** 自然语言命令解释（executeCommandByAI）。 */
    public static final String CAT_COMMAND = "command";

    /** 默认各分类每日上限（保守值，避免 token 费用与上游风控）。 */
    public static Map<String, Integer> defaultLimits() {
        Map<String, Integer> m = new LinkedHashMap<>();
        m.put(CAT_AI_CUSTOM, 200);
        m.put(CAT_AI_TONGYI, 100);
        m.put(CAT_AI_GEMINI, 100);
        m.put(CAT_BAIDU, 80);
        m.put(CAT_COMMAND, 30);
        return m;
    }

    /** 默认最小请求间隔（毫秒）：AI 与百度 1.5 秒，命令解释 0（人工触发）。 */
    public static Map<String, Long> defaultIntervals() {
        Map<String, Long> m = new LinkedHashMap<>();
        m.put(CAT_AI_CUSTOM, 1_500L);
        m.put(CAT_AI_TONGYI, 1_500L);
        m.put(CAT_AI_GEMINI, 1_500L);
        m.put(CAT_BAIDU, 1_500L);
        m.put(CAT_COMMAND, 0L);
        return m;
    }

    private final Store store;
    private final String scope;
    private final Map<String, Integer> limits;
    private final Map<String, Long> intervals;
    private final Map<String, Integer> counts = new LinkedHashMap<>();
    private final Map<String, Long> lastRequestAt = new LinkedHashMap<>();

    private String dayKey = "";
    private boolean loaded;

    public AnswerAIBudget(Store store, String scope, long nowMillis) {
        this(store, scope, defaultLimits(), defaultIntervals(), nowMillis);
    }

    public AnswerAIBudget(Store store, String scope, Map<String, Integer> limits,
                          Map<String, Long> intervals, long nowMillis) {
        this.store = store;
        this.scope = scope == null ? "" : scope;
        this.limits = new LinkedHashMap<>();
        if (limits != null) {
            for (Map.Entry<String, Integer> e : limits.entrySet()) {
                String k = norm(e.getKey());
                if (!k.isEmpty()) {
                    this.limits.put(k, Math.max(0, e.getValue() == null ? 0 : e.getValue()));
                }
            }
        }
        this.intervals = new LinkedHashMap<>();
        if (intervals != null) {
            for (Map.Entry<String, Long> e : intervals.entrySet()) {
                String k = norm(e.getKey());
                if (!k.isEmpty()) {
                    this.intervals.put(k, Math.max(0L, e.getValue() == null ? 0L : e.getValue()));
                }
            }
        }
        roll(nowMillis);
    }

    /** 对齐北京业务日：跨天清空内存计数并尝试从存储加载当日记录（读操作不落盘）。 */
    public synchronized void roll(long nowMillis) {
        String today = AnswerAIClock.todayKey(nowMillis);
        if (loaded && today.equals(dayKey)) {
            return;
        }
        dayKey = today;
        counts.clear();
        lastRequestAt.clear();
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
            if (!today.equals(jo.optString("day", "")) || !scope.equals(jo.optString("scope", ""))) {
                return;
            }
            JSONObject c = jo.optJSONObject("counts");
            if (c != null) {
                for (Iterator<String> it = c.keys(); it.hasNext(); ) {
                    String k = it.next();
                    int v = Math.max(0, c.optInt(k, 0));
                    if (!norm(k).isEmpty() && v > 0) {
                        counts.put(norm(k), v);
                    }
                }
            }
        } catch (Throwable ignored) {
            counts.clear();
        }
    }

    /** 今日该分类是否还有额度（未知分类或额度为 0 返回 false）。 */
    public synchronized boolean canConsume(String category, long nowMillis) {
        if (PerformanceMode.isUnlimitedBudget()) {
            return true;
        }
        roll(nowMillis);
        int limit = limitOf(category);
        return limit > 0 && countOf(category) < limit;
    }

    /** 占用一次额度并落盘；超限返回 false 且不计数、不写盘。 */
    public synchronized boolean tryConsume(String category, long nowMillis) {
        if (PerformanceMode.isUnlimitedBudget()) {
            return true;
        }
        roll(nowMillis);
        if (!canConsume(category, nowMillis)) {
            return false;
        }
        String cat = norm(category);
        counts.put(cat, countOf(cat) + 1);
        persist();
        return true;
    }

    /**
     * 距离下一次允许请求还需等待的毫秒数（按分类最小间隔，仅内存记忆）。
     * 同一分类首次请求或间隔配置为 0 时返回 0。
     */
    public synchronized long delayBefore(String category, long nowMillis) {
        if (PerformanceMode.isCooldownOff()) {
            return 0L;
        }
        String cat = norm(category);
        Long interval = intervals.get(cat);
        if (interval == null || interval <= 0L) {
            return 0L;
        }
        Long last = lastRequestAt.get(cat);
        if (last == null) {
            return 0L;
        }
        long wait = last + interval - nowMillis;
        return Math.max(0L, wait);
    }

    /** 记录某分类最近一次请求时间（调用方在真正发请求前/后调用均可）。 */
    public synchronized void markRequest(String category, long nowMillis) {
        String cat = norm(category);
        if (cat.isEmpty()) {
            return;
        }
        lastRequestAt.put(cat, nowMillis);
    }

    public synchronized int count(String category, long nowMillis) {
        roll(nowMillis);
        return countOf(category);
    }

    public synchronized int remaining(String category, long nowMillis) {
        roll(nowMillis);
        return Math.max(0, limitOf(category) - countOf(category));
    }

    /** 某分类的每日上限（未配置返回 0）。 */
    public synchronized int limit(String category) {
        return limitOf(category);
    }

    /** 某分类的最小间隔毫秒数（未配置返回 0）。 */
    public synchronized long interval(String category) {
        Long v = intervals.get(norm(category));
        return v == null ? 0L : Math.max(0L, v);
    }

    public synchronized String dayKey() {
        return dayKey;
    }

    public synchronized String scope() {
        return scope;
    }

    private int limitOf(String category) {
        Integer v = limits.get(norm(category));
        return v == null ? 0 : Math.max(0, v);
    }

    private int countOf(String category) {
        Integer v = counts.get(norm(category));
        return v == null ? 0 : v;
    }

    private static String norm(String s) {
        return s == null ? "" : s.trim();
    }

    private void persist() {
        if (store == null) {
            return;
        }
        try {
            JSONObject jo = new JSONObject();
            jo.put("day", dayKey);
            jo.put("scope", scope);
            JSONObject c = new JSONObject();
            for (Map.Entry<String, Integer> e : counts.entrySet()) {
                if (e.getValue() != null && e.getValue() > 0) {
                    c.put(e.getKey(), e.getValue());
                }
            }
            jo.put("counts", c);
            store.write(jo.toString());
        } catch (Throwable ignored) {
            // 落盘失败不影响本轮内存计数，下次成功写入时覆盖
        }
    }
}
