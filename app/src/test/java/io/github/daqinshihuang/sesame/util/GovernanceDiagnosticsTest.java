package io.github.daqinshihuang.sesame.util;

import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** 治理层拦截诊断聚合验证。 */
public class GovernanceDiagnosticsTest {

    @Before
    public void setUp() {
        GovernanceDiagnostics.clear();
    }

    @Test
    public void aggregatesByModuleCategoryAndReason() {
        GovernanceDiagnostics.record("森林", "forest.collect", GovernancePolicy.Reason.BUDGET);
        GovernanceDiagnostics.record("森林", "forest.collect", GovernancePolicy.Reason.BUDGET);
        GovernanceDiagnostics.record("森林", "forest.task", GovernancePolicy.Reason.ROUND_LIMIT);
        GovernanceDiagnostics.record("会员", "sesame.claim", GovernancePolicy.Reason.KEY_ATTEMPTS);

        assertEquals(2, GovernanceDiagnostics.count("森林", "forest.collect", GovernancePolicy.Reason.BUDGET));
        assertEquals(1, GovernanceDiagnostics.count("森林", "forest.task", GovernancePolicy.Reason.ROUND_LIMIT));
        assertEquals(0, GovernanceDiagnostics.count("森林", "forest.task", GovernancePolicy.Reason.BUDGET));
        assertEquals(3, GovernanceDiagnostics.todaySkipped("森林"));
        assertEquals(1, GovernanceDiagnostics.todaySkipped("会员"));
        assertEquals(0, GovernanceDiagnostics.todaySkipped(null));
    }

    @Test
    public void summarySortsByCountAndHonorsTopN() {
        GovernanceDiagnostics.record("会员", "sesame.claim", GovernancePolicy.Reason.BUDGET);
        GovernanceDiagnostics.record("森林", "forest.collect", GovernancePolicy.Reason.ROUND_LIMIT);
        GovernanceDiagnostics.record("森林", "forest.collect", GovernancePolicy.Reason.ROUND_LIMIT);
        GovernanceDiagnostics.record("森林", null, GovernancePolicy.Reason.CIRCUIT_BREAK);

        String text = GovernanceDiagnostics.summary(10);
        assertTrue(text, text.startsWith("森林·forest.collect·单轮上限=2次"));
        assertTrue(text, text.contains("森林·全局·熔断暂停=1次"));
        assertTrue(text, text.contains("会员·sesame.claim·今日预算=1次"));
        assertTrue(GovernanceDiagnostics.summary(1).startsWith("森林·forest.collect·单轮上限=2次"));
    }

    @Test
    public void ignoresInvalidInputAndClears() {
        GovernanceDiagnostics.record(null, "x", GovernancePolicy.Reason.BUDGET);
        GovernanceDiagnostics.record("", "x", GovernancePolicy.Reason.BUDGET);
        GovernanceDiagnostics.record("森林", "x", null);
        assertEquals("", GovernanceDiagnostics.summary(5));

        GovernanceDiagnostics.record("森林", "x", GovernancePolicy.Reason.BUDGET);
        GovernanceDiagnostics.clear();
        assertEquals(0, GovernanceDiagnostics.todaySkipped("森林"));
        assertEquals("", GovernanceDiagnostics.summary(5));
    }
}
