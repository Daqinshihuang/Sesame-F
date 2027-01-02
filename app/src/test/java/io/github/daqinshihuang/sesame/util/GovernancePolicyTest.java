package io.github.daqinshihuang.sesame.util;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 请求治理分级策略验证：必需动作与可选探索分层、覆盖额度优先。 */
public class GovernancePolicyTest {

    @Test
    public void essentialCategoriesAreWiderThanBase() {
        assertTrue(GovernancePolicy.isEssential("forest.collect"));
        assertTrue(GovernancePolicy.isEssential("forest.task"));
        assertTrue(GovernancePolicy.isEssential(" sesame.claim "));
        assertTrue(GovernancePolicy.isEssential("cert.receive"));
        assertTrue(GovernancePolicy.isEssential("game.prize"));
        assertTrue(GovernancePolicy.isEssential("gold.collect"));
        assertFalse(GovernancePolicy.isEssential("forest.visit"));
        assertFalse(GovernancePolicy.isEssential(null));
        assertEquals(10 * GovernancePolicy.ESSENTIAL_MULTIPLIER,
                GovernancePolicy.effectiveLimit("forest.collect", 10, null));
        assertEquals(10, GovernancePolicy.effectiveLimit("forest.visit", 10, null));
    }

    @Test
    public void overrideWinsAndIsClamped() {
        assertEquals(4, GovernancePolicy.effectiveLimit("forest.collect", 10, 4));
        assertEquals(0, GovernancePolicy.effectiveLimit("forest.collect", 10, -1));
        assertEquals(0, GovernancePolicy.effectiveLimit("forest.collect", null, null));
        assertEquals(0, GovernancePolicy.effectiveLimit("forest.collect", 0, null));
    }

    @Test
    public void suggestedLimitGrowsWithFriendsAndDensity() {
        assertEquals(0, GovernancePolicy.suggestedLimit(0, 100, 10));
        int low = GovernancePolicy.suggestedLimit(10, 20, 30);
        int high = GovernancePolicy.suggestedLimit(10, 200, 10);
        assertTrue("好友更多、轮次更密时建议额度应更高", high > low);
        assertTrue(low >= 10);
        assertTrue("建议额度最多为基础值 10 倍", high <= 100);
        assertEquals(GovernancePolicy.suggestedLimit(10, 100, 0),
                GovernancePolicy.suggestedLimit(10, 100, -1));
    }

    @Test
    public void budgetScaleAppliesToDefaultAndYieldsToOverride() {
        try {
            GovernancePolicy.setBudgetScalePercent(100);
            assertEquals(100, GovernancePolicy.budgetScalePercent());
            // forest.collect 属 CORE 主链动作，自适应预算倍率为 5
            assertEquals(50, GovernancePolicy.effectiveLimit("forest.collect", 10, null));
            GovernancePolicy.setBudgetScalePercent(200);
            assertEquals(100, GovernancePolicy.effectiveLimit("forest.collect", 10, null));
            assertEquals(20, GovernancePolicy.effectiveLimit("forest.visit", 10, null));
            assertEquals("显式覆盖优先于全局倍率",
                    15, GovernancePolicy.effectiveLimit("forest.collect", 10, 15));
            GovernancePolicy.setBudgetScalePercent(9999);
            assertEquals(GovernancePolicy.MAX_BUDGET_SCALE_PERCENT, GovernancePolicy.budgetScalePercent());
            GovernancePolicy.setBudgetScalePercent(0);
            assertEquals("非法值恢复默认", 100, GovernancePolicy.budgetScalePercent());
        } finally {
            GovernancePolicy.setBudgetScalePercent(100);
        }
    }

    @Test
    public void allReasonsHaveChineseLabels() {
        for (GovernancePolicy.Reason reason : GovernancePolicy.Reason.values()) {
            assertFalse(reason.name(), reason.label().isEmpty());
        }
    }
}
