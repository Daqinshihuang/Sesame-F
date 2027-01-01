package io.github.daqinshihuang.sesame.util;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 治理层拦截诊断：按「模块 × 分类 × 原因」聚合今日被本地拦截的次数。
 *
 * <p>过去请求被预算/熔断/单轮上限挡掉时只返回空串，日志写「无响应」，用户和排障者都看不出
 * 是本地治理拦截。这里把原因记下来，供「今日概览」与日志导出直接回答「今天为什么没领」。
 *
 * <p>纯逻辑、线程安全、按自然日清零。
 */
public final class GovernanceDiagnostics {

    private static final Map<String, AtomicInteger> COUNTS = new ConcurrentHashMap<>();
    private static volatile String dayKey = "";

    private GovernanceDiagnostics() {
    }

    public static void record(String module, String category, GovernancePolicy.Reason reason) {
        if (module == null || module.isEmpty() || reason == null) {
            return;
        }
        rollIfNeeded();
        String key = key(module, category, reason);
        COUNTS.computeIfAbsent(key, k -> new AtomicInteger()).incrementAndGet();
    }

    public static int count(String module, String category, GovernancePolicy.Reason reason) {
        rollIfNeeded();
        AtomicInteger v = COUNTS.get(key(module, category, reason));
        return v == null ? 0 : v.get();
    }

    /** 某模块今日被本地治理拦截的总次数。 */
    public static int todaySkipped(String module) {
        rollIfNeeded();
        if (module == null || module.isEmpty()) {
            return 0;
        }
        String prefix = module + "|";
        int total = 0;
        for (Map.Entry<String, AtomicInteger> e : COUNTS.entrySet()) {
            if (e.getKey().startsWith(prefix)) {
                total += e.getValue().get();
            }
        }
        return total;
    }

    /** 今日拦截摘要（按次数降序，最多 topN 条），空串表示没有被拦截。 */
    public static String summary(int topN) {
        rollIfNeeded();
        List<Map.Entry<String, AtomicInteger>> list = new ArrayList<>(COUNTS.entrySet());
        list.sort(Comparator.<Map.Entry<String, AtomicInteger>>comparingInt(
                (Map.Entry<String, AtomicInteger> e) -> e.getValue().get()).reversed());
        StringBuilder sb = new StringBuilder();
        int limit = Math.max(1, topN);
        int n = 0;
        for (Map.Entry<String, AtomicInteger> e : list) {
            String[] parts = e.getKey().split("\\|", -1);
            if (parts.length < 3 || e.getValue().get() <= 0) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append("；");
            }
            sb.append(parts[0]).append('·')
                    .append(parts[1].isEmpty() ? "全局" : parts[1]).append('·')
                    .append(parts[2]).append('=').append(e.getValue().get()).append("次");
            if (++n >= limit) {
                break;
            }
        }
        return sb.toString();
    }

    /** 仅供诊断与单测清空。 */
    public static void clear() {
        COUNTS.clear();
        dayKey = LocalDate.now().toString();
    }

    private static String key(String module, String category, GovernancePolicy.Reason reason) {
        return module + "|" + (category == null ? "" : category.trim()) + "|" + reason.label();
    }

    private static void rollIfNeeded() {
        String today = LocalDate.now().toString();
        if (today.equals(dayKey)) {
            return;
        }
        synchronized (GovernanceDiagnostics.class) {
            if (!today.equals(dayKey)) {
                dayKey = today;
                COUNTS.clear();
            }
        }
    }
}
