package io.github.daqinshihuang.sesame.rpc.intervallimit;

import java.util.Map;

public interface IntervalLimit {

    Integer getInterval();

    Long getTime();

    void setTime(Long time);

    /**
     * 统一的节流等待执行：RPC 与 MTOP 两套限频表共用同一份实现，
     * 避免同一套「冷却开关 + 时间戳 + sleep」逻辑维护两份。
     */
    static void enter(Map<String, IntervalLimit> limits, String key, IntervalLimit fallback) {
        if (io.github.daqinshihuang.sesame.data.PerformanceMode.isCooldownOff()) {
            return;
        }
        IntervalLimit limit = limits.get(key);
        if (limit == null) {
            limit = fallback;
        }
        synchronized (limit) {
            long sleep = limit.getInterval() - System.currentTimeMillis() + limit.getTime();
            if (sleep > 0) {
                io.github.daqinshihuang.sesame.util.TimeUtil.sleep(sleep);
            }
            limit.setTime(System.currentTimeMillis());
        }
    }

}