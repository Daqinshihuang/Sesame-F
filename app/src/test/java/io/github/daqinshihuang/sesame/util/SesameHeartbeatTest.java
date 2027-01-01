package io.github.daqinshihuang.sesame.util;

import org.junit.Test;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import io.github.daqinshihuang.sesame.rpc.intervallimit.IntervalLimit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** 统一后台心跳与共用限频入口的纯逻辑验证。 */
public class SesameHeartbeatTest {

    @Test
    public void nextIntervalIsAdaptive() {
        assertEquals(SesameHeartbeat.BUSY_INTERVAL_MS, SesameHeartbeat.nextInterval(true));
        assertEquals(SesameHeartbeat.IDLE_INTERVAL_MS, SesameHeartbeat.nextInterval(false));
        assertTrue(SesameHeartbeat.IDLE_INTERVAL_MS > SesameHeartbeat.BUSY_INTERVAL_MS);
    }

    @Test
    public void registerIsIdempotentAndIsolatesTickFailure() throws InterruptedException {
        int before = SesameHeartbeat.taskCount();
        CountDownLatch latch = new CountDownLatch(1);
        AtomicInteger okRuns = new AtomicInteger();
        SesameHeartbeat.register("heartbeat-test-boom", () -> {
            throw new IllegalStateException("boom");
        }, () -> false);
        Runnable okTick = () -> {
            okRuns.incrementAndGet();
            latch.countDown();
        };
        SesameHeartbeat.register("heartbeat-test-ok", okTick, () -> false);
        // 同名重复注册不应新增条目，也不应破坏首轮待执行的 tick
        SesameHeartbeat.register("heartbeat-test-ok", okTick, () -> false);
        assertEquals(before + 2, SesameHeartbeat.taskCount());
        assertTrue("首轮心跳应立即执行且不受其它 tick 异常影响", latch.await(3, TimeUnit.SECONDS));
        assertTrue(okRuns.get() >= 1);
    }

    @Test
    public void intervalLimitEnterUpdatesTimestamp() {
        Map<String, IntervalLimit> limits = new ConcurrentHashMap<>();
        IntervalLimit zero = new DefaultIntervalLimit(0);
        limits.put("test.api", zero);
        zero.setTime(0L);
        IntervalLimit.enter(limits, "test.api", new DefaultIntervalLimit(0));
        assertTrue("限频入口应刷新时间戳", zero.getTime() > 0L);
    }

    private static final class DefaultIntervalLimit implements IntervalLimit {
        private final int interval;
        private long time;

        DefaultIntervalLimit(int interval) {
            this.interval = interval;
        }

        @Override
        public Integer getInterval() {
            return interval;
        }

        @Override
        public Long getTime() {
            return time;
        }

        @Override
        public void setTime(Long time) {
            this.time = time;
        }
    }
}
