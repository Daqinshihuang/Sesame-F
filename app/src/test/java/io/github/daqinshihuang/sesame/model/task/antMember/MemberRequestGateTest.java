package io.github.daqinshihuang.sesame.model.task.antMember;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.Test;

public class MemberRequestGateTest {

    private static MemberRequestGate gate(int maxPerRound, int roundBudget, List<String> consumed) {
        return new MemberRequestGate("test",
                new MemberActionPacer(maxPerRound, 400L, 200L, 3),
                new MemberLoopGuard(roundBudget, 4, 2, 3, 3),
                category -> {
                    consumed.add(category);
                    return true;
                });
    }

    @Test
    public void startsOpenAndSuccessRecordsConsumePacerAndGuard() {
        List<String> consumed = new ArrayList<>();
        MemberRequestGate gate = gate(5, 5, consumed);
        assertTrue(gate.isStopped() == false);
        assertTrue(gate.record(MemberResultPolicy.Outcome.SUCCESS));
        assertEquals(1, gate.pacer().used());
        assertFalse(gate.isStopped());
    }

    @Test
    public void requestBudgetExhaustionStopsGate() {
        List<String> consumed = new ArrayList<>();
        MemberRequestGate gate = gate(2, 2, consumed);
        assertTrue(gate.tryRequest());
        assertTrue(gate.tryRequest());
        assertFalse(gate.tryRequest());
        assertTrue(gate.isStopped());
        assertEquals(MemberLoopGuard.StopReason.BUDGET, gate.guardStopReason());
    }

    @Test
    public void keyAttemptsAreCappedPerKey() {
        List<String> consumed = new ArrayList<>();
        MemberRequestGate gate = gate(9, 9, consumed);
        assertTrue(gate.tryRequest("task-1", 2));
        assertTrue(gate.tryRequest("task-1", 2));
        assertFalse(gate.tryRequest("task-1", 2));
        assertEquals(MemberLoopGuard.StopReason.KEY_ATTEMPTS, gate.guardStopReason());
    }

    @Test
    public void claimDeduplicatesWithinRoundAndResetsOnBeginRound() {
        List<String> consumed = new ArrayList<>();
        MemberRequestGate gate = gate(5, 5, consumed);
        assertTrue(gate.claim("ad-1"));
        assertFalse(gate.claim("ad-1"));
        assertTrue(gate.claim("ad-2"));
        gate.beginRound();
        assertTrue(gate.claim("ad-1"));
    }

    @Test
    public void consecutiveFailuresTripPacerAndGuard() {
        List<String> consumed = new ArrayList<>();
        MemberRequestGate gate = gate(9, 9, consumed);
        gate.record(MemberResultPolicy.Outcome.RETRYABLE);
        gate.record(MemberResultPolicy.Outcome.RETRYABLE);
        assertFalse(gate.isStopped());
        gate.record(MemberResultPolicy.Outcome.RETRYABLE);
        assertTrue(gate.isStopped());
        assertEquals(MemberActionPacer.StopReason.CONSECUTIVE_FAILURES, gate.pacerStopReason());
    }

    @Test
    public void riskControlStopsImmediately() {
        List<String> consumed = new ArrayList<>();
        MemberRequestGate gate = gate(9, 9, consumed);
        assertFalse(gate.record(MemberResultPolicy.Outcome.RISK_CONTROL));
        assertTrue(gate.isStopped());
        assertEquals(MemberActionPacer.StopReason.RISK_CONTROL, gate.pacerStopReason());
    }

    @Test
    public void budgetGateReceivesCategoryAndCanBlock() {
        List<String> consumed = new ArrayList<>();
        MemberRequestGate open = gate(5, 5, consumed);
        assertTrue(open.consumeBudget(MemberActionBudget.CAT_GAME_SIGN));
        assertEquals(1, consumed.size());
        assertEquals(MemberActionBudget.CAT_GAME_SIGN, consumed.get(0));

        MemberRequestGate blocked = new MemberRequestGate("blocked",
                new MemberActionPacer(), new MemberLoopGuard(), category -> false);
        assertFalse(blocked.consumeBudget(MemberActionBudget.CAT_BEAN_INDEX));
    }

    @Test
    public void budgetExhaustionSkipsItemInsteadOfStoppingRound() {
        // 一个分类打满（如运动「其它」）不应把整轮熔断掉，否则文体中心/抢好友/任务等后续步骤全部 0 秒结束
        MemberRequestGate gate = new MemberRequestGate("budget",
                new MemberActionPacer(), new MemberLoopGuard(),
                category -> !MemberActionBudget.CAT_SPORTS_OTHER.equals(category));
        gate.beginRound();
        for (int i = 0; i < 5; i++) {
            assertFalse(gate.consumeBudget(MemberActionBudget.CAT_SPORTS_OTHER));
        }
        assertFalse(gate.isStopped());
        assertTrue(gate.consumeBudget(MemberActionBudget.CAT_SPORTS_TASK));
    }

    @Test
    public void pacerDelayGrowsAfterRecord() {
        List<String> consumed = new ArrayList<>();
        MemberRequestGate gate = gate(5, 5, consumed);
        long now = 1_800_000_000_000L;
        gate.pacer().record(MemberResultPolicy.Outcome.SUCCESS, now);
        long delay = gate.delayBeforeNext(now);
        assertTrue(delay >= 400L && delay <= 600L);
        assertEquals(0L, gate.delayBeforeNext(now + 10_000L));
    }

    @Test
    public void beginDayIfNeededKeepsSameDayStateAndResetsNextDay() {
        List<String> consumed = new ArrayList<>();
        MemberRequestGate gate = gate(9, 9, consumed);
        long day1 = 1_800_000_000_000L;
        gate.beginDayIfNeeded(day1);
        gate.record(MemberResultPolicy.Outcome.RISK_CONTROL);
        assertTrue(gate.isStopped());

        gate.beginDayIfNeeded(day1 + 60_000L);
        assertTrue(gate.isStopped());

        gate.beginDayIfNeeded(day1 + MemberClock.DAY_MS);
        assertFalse(gate.isStopped());
        assertEquals(0, gate.pacer().used());
    }

    @Test
    public void beginRoundResetsPacerGuardAndDayKey() {
        List<String> consumed = new ArrayList<>();
        MemberRequestGate gate = gate(9, 9, consumed);
        // 3.9.1：终态不再熔断整轮，这里改用上限类结果触发熔断以验证 beginRound 会重置
        gate.record(MemberResultPolicy.Outcome.QUOTA_LIMIT);
        assertTrue(gate.isStopped());
        gate.beginRound();
        assertFalse(gate.isStopped());
        assertTrue(gate.tryRequest());
        assertEquals(1, gate.guard().used());
    }
}
