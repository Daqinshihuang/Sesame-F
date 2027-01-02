package io.github.daqinshihuang.sesame.model.task.antMember;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class MemberLoopGuardTest {

    // 3.9.1：仅为 QUOTA_LIMIT/RISK_CONTROL 熔断；102 计入连续失败，终态/不支持只跳过单项。

    @Test
    public void budgetCapsRequestsPerRound() {
        MemberLoopGuard g = new MemberLoopGuard(3, 12, 3);
        assertTrue(g.tryRequest());
        assertTrue(g.tryRequest());
        assertTrue(g.tryRequest());
        assertFalse(g.tryRequest());
        assertEquals(3, g.used());
        assertEquals(MemberLoopGuard.StopReason.BUDGET, g.stopReason());
    }

    @Test
    public void perKeyAttemptsAreCapped() {
        MemberLoopGuard g = new MemberLoopGuard(10, 12, 2, 3, 3);
        assertTrue(g.tryRequest("gold", "t1"));
        assertTrue(g.tryRequest("gold", "t1"));
        assertFalse(g.tryRequest("gold", "t1"));
        assertEquals(MemberLoopGuard.StopReason.KEY_ATTEMPTS, g.stopReason());
        assertEquals(2, g.attempts("gold", "t1"));
    }

    @Test
    public void claimDeduplicatesWithinRoundAndResets() {
        MemberLoopGuard g = new MemberLoopGuard();
        assertTrue(g.claim("browse", "taskA"));
        assertFalse(g.claim("browse", "taskA"));
        assertTrue(g.isClaimed("browse", "taskA"));
        assertTrue(g.claim("browse", "taskB"));
        g.beginRound();
        assertFalse(g.isClaimed("browse", "taskA"));
        assertTrue(g.claim("browse", "taskA"));
    }

    @Test
    public void beginRoundClearsCounters() {
        MemberLoopGuard g = new MemberLoopGuard(5, 2, 3);
        assertTrue(g.tryRequest("x", "1"));
        assertTrue(g.tryNextRound());
        assertFalse(g.record(MemberResultPolicy.Outcome.RISK_CONTROL));
        assertTrue(g.isStopped());
        g.beginRound();
        assertFalse(g.isStopped());
        assertEquals(0, g.used());
        assertEquals(0, g.rounds());
        assertEquals(0, g.attempts("x", "1"));
        assertTrue(g.canRequest());
    }

    @Test
    public void stopOutcomesMapToReasons() {
        MemberLoopGuard g = new MemberLoopGuard();
        assertFalse(g.record(MemberResultPolicy.Outcome.RISK_CONTROL));
        assertEquals(MemberLoopGuard.StopReason.RISK_CONTROL, g.stopReason());

        g.beginRound();
        assertFalse(g.record(MemberResultPolicy.Outcome.QUOTA_LIMIT));
        assertEquals(MemberLoopGuard.StopReason.QUOTA_LIMIT, g.stopReason());

        g.beginRound();
        // 102 只算软失败：单次仍可继续，计入连续失败
        assertTrue(g.record(MemberResultPolicy.Outcome.SERVER_BUSY));
        assertEquals(MemberLoopGuard.StopReason.NONE, g.stopReason());
        assertEquals(1, g.consecutiveFailures());

        g.beginRound();
        // 终态/不支持：不熔断整轮，也不计入连续失败
        assertTrue(g.record(MemberResultPolicy.Outcome.TERMINAL));
        assertEquals(MemberLoopGuard.StopReason.NONE, g.stopReason());
        assertEquals(0, g.consecutiveFailures());
        assertTrue(g.record(MemberResultPolicy.Outcome.UNSUPPORTED));
        assertEquals(MemberLoopGuard.StopReason.NONE, g.stopReason());
        assertEquals(0, g.consecutiveFailures());
    }

    @Test
    public void repeatedServerBusyTripsConsecutiveFailures() {
        MemberLoopGuard g = new MemberLoopGuard();
        // 默认连续失败阈值 6 次：前 5 次仍可继续，第 6 次熔断
        for (int i = 0; i < MemberLoopGuard.DEFAULT_MAX_CONSECUTIVE_FAILURES - 1; i++) {
            assertTrue(g.record(MemberResultPolicy.Outcome.SERVER_BUSY));
        }
        assertFalse(g.record(MemberResultPolicy.Outcome.SERVER_BUSY));
        assertEquals(MemberLoopGuard.StopReason.CONSECUTIVE_FAILURES, g.stopReason());
    }

    @Test
    public void consecutiveFailuresTripAndSuccessResets() {
        MemberLoopGuard g = new MemberLoopGuard();
        assertTrue(g.record(MemberResultPolicy.Outcome.RETRYABLE));
        assertTrue(g.record(MemberResultPolicy.Outcome.UNKNOWN));
        assertTrue(g.record(MemberResultPolicy.Outcome.SUCCESS));
        assertEquals(0, g.consecutiveFailures());
        for (int i = 0; i < MemberLoopGuard.DEFAULT_MAX_CONSECUTIVE_FAILURES - 1; i++) {
            assertTrue(g.record(MemberResultPolicy.Outcome.RETRYABLE));
        }
        assertFalse(g.record(MemberResultPolicy.Outcome.RETRYABLE));
        assertEquals(MemberLoopGuard.StopReason.CONSECUTIVE_FAILURES, g.stopReason());
    }

    @Test
    public void repeatedSignatureTripsNoProgress() {
        MemberLoopGuard g = new MemberLoopGuard();
        assertTrue(g.noteIteration("a=1"));
        assertTrue(g.noteIteration("a=1"));
        assertFalse(g.noteIteration("a=1"));
        assertEquals(MemberLoopGuard.StopReason.NO_PROGRESS, g.stopReason());

        g.beginRound();
        assertTrue(g.noteIteration("a=1"));
        assertTrue(g.noteIteration("a=2"));
        assertTrue(g.noteIteration("a=2"));
        assertFalse(g.stopReason() == MemberLoopGuard.StopReason.NO_PROGRESS);
    }

    @Test
    public void maxRoundsIsEnforced() {
        MemberLoopGuard g = new MemberLoopGuard(10, 2, 3);
        assertTrue(g.tryNextRound());
        assertTrue(g.tryNextRound());
        assertFalse(g.tryNextRound());
        assertEquals(2, g.rounds());
        assertFalse(g.tryNextRound());
    }
}
