package io.github.daqinshihuang.sesame.util;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 单轮执行遥测：把「为什么慢 / 快在哪」变成一行可比对的结构化摘要（纯 Java、线程安全）。
 *
 * <p>此前 runtime 日志只有零散业务短句，无法回答「这一轮发了多少请求、被哪类门控挡了多少次、
 * 并发槽用了多少、耗时在哪」。本类在主轮开始/结束各记一次，由 {@code ApplicationHook} 输出一行
 * 「轮次摘要」，便于和 GR 的 `任务流程🏁运行结束` 直接做量化对比。
 *
 * <p>只记计数、不记请求体，不触碰用户隐私数据。
 */
public final class RoundTelemetry {

    private static final AtomicLong ROUND_SEQ = new AtomicLong();
    private static final AtomicLong START_AT = new AtomicLong();
    private static final AtomicInteger RPC_OK = new AtomicInteger();
    private static final AtomicInteger RPC_FAIL = new AtomicInteger();
    private static final AtomicInteger ACTIONS = new AtomicInteger();
    private static final Map<String, AtomicInteger> GATE_DENIES = new LinkedHashMap<>();

    private RoundTelemetry() {
    }

    /** 开一轮：清零上轮计数。 */
    public static long beginRound(long nowMillis) {
        RPC_OK.set(0);
        RPC_FAIL.set(0);
        ACTIONS.set(0);
        synchronized (GATE_DENIES) {
            GATE_DENIES.clear();
        }
        START_AT.set(nowMillis);
        return ROUND_SEQ.incrementAndGet();
    }

    /** 记录一次远端应答。 */
    public static void recordRpc(boolean success) {
        if (success) {
            RPC_OK.incrementAndGet();
        } else {
            RPC_FAIL.incrementAndGet();
        }
    }

    /** 记录一次业务动作（收能量 / 做任务 / 领奖）。 */
    public static void recordAction() {
        ACTIONS.incrementAndGet();
    }

    /** 记录一次门控拒绝：reason 用 {@link GovernancePolicy.Reason#name()} 或简短分类。 */
    public static void recordGateDeny(String reason) {
        if (reason == null || reason.isEmpty()) {
            return;
        }
        synchronized (GATE_DENIES) {
            AtomicInteger counter = GATE_DENIES.get(reason);
            if (counter == null) {
                counter = new AtomicInteger();
                GATE_DENIES.put(reason, counter);
            }
            counter.incrementAndGet();
        }
    }

    /** 生成一行摘要；未开轮时返回空串。 */
    public static String summary(long nowMillis, int concurrency) {
        long start = START_AT.get();
        if (start <= 0L) {
            return "";
        }
        long cost = Math.max(0L, nowMillis - start);
        int ok = RPC_OK.get();
        int fail = RPC_FAIL.get();
        StringBuilder sb = new StringBuilder();
        sb.append("轮次摘要｜#").append(ROUND_SEQ.get())
                .append(" 耗时").append(cost / 1000L).append("s")
                .append("｜并发").append(concurrency)
                .append("｜RPC ").append(ok + fail)
                .append("(成功").append(ok).append("/失败").append(fail).append(")")
                .append("｜动作").append(ACTIONS.get());
        StringBuilder denies = new StringBuilder();
        synchronized (GATE_DENIES) {
            for (Map.Entry<String, AtomicInteger> e : GATE_DENIES.entrySet()) {
                if (denies.length() > 0) {
                    denies.append('/');
                }
                denies.append(e.getKey()).append(e.getValue().get());
            }
        }
        if (denies.length() > 0) {
            sb.append("｜门控拦截 ").append(denies);
        }
        return sb.toString();
    }

    /** 结束一轮并生成摘要。 */
    public static String endRound(long nowMillis, int concurrency) {
        String line = summary(nowMillis, concurrency);
        START_AT.set(0L);
        return line;
    }

    /** 当前各门控拒绝计数快照，供诊断页与单测。 */
    public static Map<String, Integer> gateDenySnapshot() {
        Map<String, Integer> copy = new LinkedHashMap<>();
        synchronized (GATE_DENIES) {
            for (Map.Entry<String, AtomicInteger> e : GATE_DENIES.entrySet()) {
                copy.put(e.getKey(), e.getValue().get());
            }
        }
        return copy;
    }

    /** 复位全部状态（仅供单测）。 */
    public static void reset() {
        START_AT.set(0L);
        RPC_OK.set(0);
        RPC_FAIL.set(0);
        ACTIONS.set(0);
        synchronized (GATE_DENIES) {
            GATE_DENIES.clear();
        }
    }
}
