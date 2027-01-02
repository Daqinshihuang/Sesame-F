package io.github.daqinshihuang.sesame.util;

import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 自适应治理与轮次遥测单测（纯 Java，无 Android 依赖）。 */
public class AdaptiveGovernanceTest {

    @Before
    public void setUp() {
        AdaptiveGovernance.reset();
        RoundTelemetry.reset();
    }

    @Test
    public void tierAndBudgetMultiplier() {
        assertEquals(AdaptiveGovernance.Tier.CORE, AdaptiveGovernance.tier("forest.collect"));
        assertEquals(AdaptiveGovernance.Tier.CORE, AdaptiveGovernance.tier("farm.task"));
        assertEquals(AdaptiveGovernance.Tier.ESSENTIAL, AdaptiveGovernance.tier("task.fetch"));
        assertEquals(AdaptiveGovernance.Tier.OPTIONAL, AdaptiveGovernance.tier("base.explore"));
        assertEquals(5, AdaptiveGovernance.budgetMultiplier("forest.collect"));
        assertEquals(3, AdaptiveGovernance.budgetMultiplier("task.fetch"));
        assertEquals(1, AdaptiveGovernance.budgetMultiplier("base.explore"));
        assertEquals(500, GovernancePolicy.effectiveLimit("forest.collect", 100, null));
        assertEquals(300, GovernancePolicy.effectiveLimit("task.fetch", 100, null));
        assertEquals(100, GovernancePolicy.effectiveLimit("base.explore", 100, null));
        // 显式覆盖优先
        assertEquals(42, GovernancePolicy.effectiveLimit("forest.collect", 100, 42));
    }

    @Test
    public void coreBypassesGlobalSuspendAndHigherFailureTolerance() {
        assertTrue(AdaptiveGovernance.bypassesGlobalSuspend("forest.collect"));
        assertTrue(AdaptiveGovernance.bypassesGlobalSuspend("sesame.claim"));
        assertFalse(AdaptiveGovernance.bypassesGlobalSuspend("base.explore"));
        assertTrue(AdaptiveGovernance.maxConsecutiveFailures("forest.collect") >= 6);
        assertTrue(AdaptiveGovernance.maxConsecutiveFailures("base.explore") < 6);
        assertTrue(AdaptiveGovernance.isCoreInterface("alipay.antmember.forest.h5.collectEnergy"));
        assertTrue(AdaptiveGovernance.isCoreInterface("com.alipay.antfarm.receiveFarmTaskAward"));
        assertFalse(AdaptiveGovernance.isCoreInterface("com.alipay.antfarm.unknownApi"));
    }

    @Test
    public void successPromotesConcurrencyAndShortensDispatch() {
        int baseConcurrency = AdaptiveGovernance.maxConcurrency();
        long baseInterval = AdaptiveGovernance.dispatchIntervalMs();
        assertEquals(4, baseConcurrency);
        for (int i = 0; i < 6; i++) {
            AdaptiveGovernance.record(AdaptiveGovernance.Feedback.SUCCESS, "forest.collect");
        }
        assertEquals(1, AdaptiveGovernance.boostLevel());
        assertTrue(AdaptiveGovernance.maxConcurrency() > baseConcurrency);
        assertTrue(AdaptiveGovernance.dispatchIntervalMs() < baseInterval);
        for (int i = 0; i < 12; i++) {
            AdaptiveGovernance.record(AdaptiveGovernance.Feedback.SUCCESS, "forest.collect");
        }
        assertEquals(2, AdaptiveGovernance.boostLevel());
        assertTrue(AdaptiveGovernance.dispatchIntervalMs() < baseInterval);
        assertTrue(AdaptiveGovernance.intervalFactor("forest.collect") < 0.6d);
    }

    @Test
    public void softRejectIsLocalAndDemotesOnlyAfterStreak() {
        for (int i = 0; i < 12; i++) {
            AdaptiveGovernance.record(AdaptiveGovernance.Feedback.SUCCESS, "forest.collect");
        }
        assertEquals(1, AdaptiveGovernance.boostLevel());
        double before = AdaptiveGovernance.intervalFactor("farm.task");
        AdaptiveGovernance.record(AdaptiveGovernance.Feedback.SOFT_REJECT, "farm.task");
        assertEquals(1, AdaptiveGovernance.boostLevel());
        assertTrue(AdaptiveGovernance.categoryPenalty("farm.task") == 1);
        assertTrue(AdaptiveGovernance.intervalFactor("farm.task") > before);
        // 其它分类不受局部惩罚影响
        assertEquals(before, AdaptiveGovernance.intervalFactor("forest.collect"), 0.0001d);
    }

    @Test
    public void hardRiskResetsBoostAndAllowsCoreProbe() {
        for (int i = 0; i < 18; i++) {
            AdaptiveGovernance.record(AdaptiveGovernance.Feedback.SUCCESS, "forest.collect");
        }
        assertEquals(2, AdaptiveGovernance.boostLevel());
        AdaptiveGovernance.record(AdaptiveGovernance.Feedback.HARD_RISK, null);
        assertEquals(0, AdaptiveGovernance.boostLevel());
        assertTrue(AdaptiveGovernance.inHardGuard(System.currentTimeMillis()));
        assertTrue(AdaptiveGovernance.hardGuardMs() <= 3 * 60_000L);
        assertTrue(AdaptiveGovernance.allowCoreProbe(System.currentTimeMillis() + 1000L));
        assertFalse(AdaptiveGovernance.allowCoreProbe(System.currentTimeMillis() + 2000L));
        AdaptiveGovernance.clearHardGuard();
        assertFalse(AdaptiveGovernance.inHardGuard(System.currentTimeMillis()));
    }

    @Test
    public void telemetryCountsAndSummary() {
        long t0 = 1_000_000L;
        RoundTelemetry.beginRound(t0);
        RoundTelemetry.recordRpc(true);
        RoundTelemetry.recordRpc(false);
        RoundTelemetry.recordAction();
        RoundTelemetry.recordGateDeny("SERVER_PAUSE");
        String summary = RoundTelemetry.summary(t0 + 4500L, 4);
        assertTrue(summary.contains("耗时4s"));
        assertTrue(summary.contains("并发4"));
        assertTrue(summary.contains("RPC 2(成功1/失败1)"));
        assertTrue(summary.contains("动作1"));
        assertTrue(summary.contains("SERVER_PAUSE1"));
        assertEquals(Integer.valueOf(1), RoundTelemetry.gateDenySnapshot().get("SERVER_PAUSE"));
        assertTrue(RoundTelemetry.endRound(t0 + 5000L, 4).contains("耗时5s"));
        assertEquals("", RoundTelemetry.summary(t0 + 6000L, 4));
    }
}
