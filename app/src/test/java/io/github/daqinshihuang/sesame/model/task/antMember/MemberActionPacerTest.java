package io.github.daqinshihuang.sesame.model.task.antMember;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class MemberActionPacerTest {

    // 3.9.1：102/终态/不支持不再立即熔断整轮，这里断言同步为新语义（连续失败阈值才停）。

    @Test
    public void firstRequestHasNoDelayAndIntervalHasBoundedJitter() {
        MemberActionPacer p = new MemberActionPacer(10, 450L, 350L, 3);
        assertEquals(0L, p.delayBeforeNext(1000L));
        for (int i = 0; i < 20; i++) {
            long d = p.intervalFor(i);
            assertTrue("interval=" + d, d >= 450L && d <= 800L);
        }
    }

    @Test
    public void intervalIsDeterministicForSameSequence() {
        MemberActionPacer a = new MemberActionPacer(10, 450L, 350L, 3);
        MemberActionPacer b = new MemberActionPacer(10, 450L, 350L, 3);
        for (int i = 0; i < 10; i++) {
            assertEquals(a.intervalFor(i), b.intervalFor(i));
        }
    }

    @Test
    public void delayCountsDownAfterRecord() {
        MemberActionPacer p = new MemberActionPacer(10, 450L, 350L, 3);
        assertTrue(p.record(MemberResultPolicy.Outcome.SUCCESS, 1000L));
        long expected = p.intervalFor(1);
        assertEquals(expected, p.delayBeforeNext(1000L));
        assertEquals(Math.max(0L, expected - 200L), p.delayBeforeNext(1200L));
        assertEquals(0L, p.delayBeforeNext(1000L + expected + 1L));
    }

    @Test
    public void successResetsConsecutiveFailures() {
        MemberActionPacer p = new MemberActionPacer(10, 0L, 0L, 3);
        assertTrue(p.record(MemberResultPolicy.Outcome.RETRYABLE, 1L));
        assertTrue(p.record(MemberResultPolicy.Outcome.UNKNOWN, 2L));
        assertEquals(2, p.consecutiveFailures());
        assertTrue(p.record(MemberResultPolicy.Outcome.SUCCESS, 3L));
        assertEquals(0, p.consecutiveFailures());
        assertTrue(p.record(MemberResultPolicy.Outcome.RETRYABLE, 4L));
        assertEquals(1, p.consecutiveFailures());
    }

    @Test
    public void threeConsecutiveFailuresTripCircuit() {
        MemberActionPacer p = new MemberActionPacer(10, 0L, 0L, 3);
        assertTrue(p.record(MemberResultPolicy.Outcome.RETRYABLE, 1L));
        assertTrue(p.record(MemberResultPolicy.Outcome.RETRYABLE, 2L));
        assertFalse(p.record(MemberResultPolicy.Outcome.RETRYABLE, 3L));
        assertEquals(MemberActionPacer.StopReason.CONSECUTIVE_FAILURES, p.stopReason());
        assertFalse(p.canRequest());
    }

    @Test
    public void riskQuotaStopImmediatelyWhileBusyAndTerminalOnlySkip() {
        MemberActionPacer p = new MemberActionPacer(10, 0L, 0L, 3);
        assertFalse(p.record(MemberResultPolicy.Outcome.RISK_CONTROL, 1L));
        assertEquals(MemberActionPacer.StopReason.RISK_CONTROL, p.stopReason());

        p.reset();
        assertFalse(p.record(MemberResultPolicy.Outcome.QUOTA_LIMIT, 1L));
        assertEquals(MemberActionPacer.StopReason.QUOTA_LIMIT, p.stopReason());

        // 102 只算一次软失败：单次不熔断，计入连续失败
        p.reset();
        assertTrue(p.record(MemberResultPolicy.Outcome.SERVER_BUSY, 1L));
        assertEquals(MemberActionPacer.StopReason.NONE, p.stopReason());
        assertEquals(1, p.consecutiveFailures());

        // 终态/不支持：既不熔断整轮，也不计入连续失败
        p.reset();
        assertTrue(p.record(MemberResultPolicy.Outcome.TERMINAL, 1L));
        assertEquals(MemberActionPacer.StopReason.NONE, p.stopReason());
        assertEquals(0, p.consecutiveFailures());
        assertTrue(p.record(MemberResultPolicy.Outcome.UNSUPPORTED, 2L));
        assertEquals(MemberActionPacer.StopReason.NONE, p.stopReason());
        assertEquals(0, p.consecutiveFailures());
    }

    @Test
    public void repeatedServerBusyTripsConsecutiveFailures() {
        MemberActionPacer p = new MemberActionPacer(10, 0L, 0L, 3);
        assertTrue(p.record(MemberResultPolicy.Outcome.SERVER_BUSY, 1L));
        assertTrue(p.record(MemberResultPolicy.Outcome.SERVER_BUSY, 2L));
        assertFalse(p.record(MemberResultPolicy.Outcome.SERVER_BUSY, 3L));
        assertEquals(3, p.consecutiveFailures());
        assertEquals(MemberActionPacer.StopReason.CONSECUTIVE_FAILURES, p.stopReason());
        assertFalse(p.canRequest());
    }

    @Test
    public void maxPerRoundStopsWithBudget() {
        MemberActionPacer p = new MemberActionPacer(2, 0L, 0L, 3);
        assertTrue(p.record(MemberResultPolicy.Outcome.SUCCESS, 1L));
        assertFalse(p.record(MemberResultPolicy.Outcome.SUCCESS, 2L));
        assertFalse(p.record(MemberResultPolicy.Outcome.SUCCESS, 3L));
        assertEquals(2, p.used());
        assertEquals(MemberActionPacer.StopReason.BUDGET, p.stopReason());
    }

    @Test
    public void resetClearsStateAndStopKeepsFirstReason() {
        MemberActionPacer p = new MemberActionPacer(5, 100L, 0L, 3);
        p.stop(MemberActionPacer.StopReason.SERVER_BUSY);
        p.stop(MemberActionPacer.StopReason.TERMINAL);
        assertEquals(MemberActionPacer.StopReason.SERVER_BUSY, p.stopReason());
        assertTrue(p.isStopped());
        p.reset();
        assertFalse(p.isStopped());
        assertEquals(0, p.used());
        assertEquals(0L, p.delayBeforeNext(9999L));
    }
}
