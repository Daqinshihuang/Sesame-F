package io.github.daqinshihuang.sesame.rpc.intervallimit;

import io.github.daqinshihuang.sesame.util.Log;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class RpcIntervalLimit {

    private static final IntervalLimit defaultIntervalLimit = new DefaultIntervalLimit(50);

    private static final Map<String, IntervalLimit> intervalLimitMap = new ConcurrentHashMap<>();

    public static synchronized void addIntervalLimit(String method, Integer interval) {
        addIntervalLimit(method, new DefaultIntervalLimit(interval));
    }

    public static synchronized void addIntervalLimit(String method, IntervalLimit intervalLimit) {
        if (intervalLimitMap.containsKey(method)) {
            Log.i("方法：" + method + " 间隔限制已存在");
            throw new IllegalArgumentException("方法：" + method + " 间隔限制已存在");
        }
        intervalLimitMap.put(method, intervalLimit);
    }

    public static synchronized void updateIntervalLimit(String method, Integer interval) {
        updateIntervalLimit(method, new DefaultIntervalLimit(interval));
    }

    public static synchronized void updateIntervalLimit(String method, IntervalLimit intervalLimit) {
        intervalLimitMap.put(method, intervalLimit);
    }

    public static void enterIntervalLimit(String method) {
        // 解除封印起 RPC 请求间隔为 0，也不再更新时间戳造成隐式节流。
        IntervalLimit.enter(intervalLimitMap, method, defaultIntervalLimit);
    }

    public static synchronized void clearIntervalLimit() {
        intervalLimitMap.clear();
    }

}
