package io.github.daqinshihuang.sesame.data;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** 执行强度的纯档位映射，不依赖 Android、配置文件或任务线程。 */
public class PerformanceModeTest {

    @Test
    public void optionOrderAndInvalidIndexAreStable() {
        PerformanceMode.Level[] levels = PerformanceMode.Level.values();
        String[] labels = new String[levels.length];
        for (int i = 0; i < levels.length; i++) {
            labels[i] = levels[i].getLabel();
        }
        assertArrayEquals(new String[]{"稳字当头", "轻装上阵", "解除封印", "火力全开"}, labels);
        assertEquals(PerformanceMode.Level.STEADY, PerformanceMode.Level.fromIndex(-1));
        assertEquals(PerformanceMode.Level.STEADY, PerformanceMode.Level.fromIndex(4));
    }

    @Test
    public void disabledSwitchDisablesEveryCapability() {
        PerformanceMode.State state = PerformanceMode.evaluate(false, PerformanceMode.Level.FULL);
        assertFalse(state.isCircuitBreakerOff());
        assertFalse(state.isRiskControlOff());
        assertFalse(state.isCooldownOff());
        assertFalse(state.isUnlimitedBudget());
        assertFalse(state.isAggressiveRetry());
        assertFalse(state.isMinInterval());
    }

    @Test
    public void capabilitiesIncreaseOnlyAtTheirSpecifiedLevels() {
        PerformanceMode.State steady = PerformanceMode.evaluate(true, PerformanceMode.Level.STEADY);
        assertFalse(steady.isCircuitBreakerOff());
        assertFalse(steady.isRiskControlOff());
        assertFalse(steady.isCooldownOff());
        assertFalse(steady.isUnlimitedBudget());

        PerformanceMode.State light = PerformanceMode.evaluate(true, PerformanceMode.Level.LIGHT);
        assertTrue(light.isCircuitBreakerOff());
        assertFalse(light.isRiskControlOff());
        assertFalse(light.isCooldownOff());
        assertFalse(light.isUnlimitedBudget());
        assertFalse(light.isAggressiveRetry());
        assertFalse(light.isMinInterval());

        PerformanceMode.State unsealed = PerformanceMode.evaluate(true, PerformanceMode.Level.UNSEALED);
        assertTrue(unsealed.isCircuitBreakerOff());
        assertTrue(unsealed.isRiskControlOff());
        assertTrue(unsealed.isCooldownOff());
        assertFalse(unsealed.isUnlimitedBudget());
        assertFalse(unsealed.isAggressiveRetry());
        assertFalse(unsealed.isMinInterval());

        PerformanceMode.State full = PerformanceMode.evaluate(true, PerformanceMode.Level.FULL);
        assertTrue(full.isCircuitBreakerOff());
        assertTrue(full.isRiskControlOff());
        assertTrue(full.isCooldownOff());
        assertTrue(full.isUnlimitedBudget());
        assertTrue(full.isAggressiveRetry());
        assertTrue(full.isMinInterval());
    }
}
