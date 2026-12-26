package io.github.daqinshihuang.sesame.data.modelFieldExt;

import com.fasterxml.jackson.annotation.JsonIgnore;

import io.github.daqinshihuang.sesame.data.AccountSwitchConfig;
import io.github.daqinshihuang.sesame.data.GlobalConfigField;
import io.github.daqinshihuang.sesame.data.PerformanceMode;

/** 执行强度档位，四个选项与公共配置中的 0~3 一一对应。 */
public final class PerformanceModeChoiceModelField extends ChoiceModelField implements GlobalConfigField {

    public PerformanceModeChoiceModelField(String code, String name, Integer value,
                                           String[] choices, String[] descriptions) {
        super(code, name, value, choices, descriptions);
    }

    @Override
    public Integer getValue() {
        return PerformanceMode.getLevel().getIndex();
    }

    @Override
    @JsonIgnore
    public String getConfigValue() {
        return String.valueOf(getValue());
    }

    @Override
    @JsonIgnore
    public void setConfigValue(String configValue) {
        applyGlobalValue(configValue);
    }

    @Override
    public boolean applyGlobalValue(Object value) {
        int index = PerformanceMode.Level.STEADY.getIndex();
        if (value instanceof Number) {
            index = ((Number) value).intValue();
        } else if (value != null) {
            try {
                index = Integer.parseInt(String.valueOf(value));
            } catch (NumberFormatException ignored) {
                // 非法输入回退默认档，不能按未校验下标写盘。
            }
        }
        int normalized = PerformanceMode.Level.fromIndex(index).getIndex();
        boolean saved = AccountSwitchConfig.setPerformanceModeLevel(normalized);
        super.setObjectValue(saved ? normalized : PerformanceMode.getLevel().getIndex());
        return saved;
    }
}
