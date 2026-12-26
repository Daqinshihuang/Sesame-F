package io.github.daqinshihuang.sesame.data.modelFieldExt;

import com.fasterxml.jackson.annotation.JsonIgnore;

import io.github.daqinshihuang.sesame.data.AccountSwitchConfig;
import io.github.daqinshihuang.sesame.data.GlobalConfigField;
import io.github.daqinshihuang.sesame.data.PerformanceMode;

/** 执行强度总开关，值读写公共配置文件，不进入任何账号的 config_v2。 */
public final class PerformanceModeBooleanModelField extends BooleanModelField implements GlobalConfigField {

    public PerformanceModeBooleanModelField(String code, String name, Boolean value) {
        super(code, name, value);
    }

    @Override
    public Boolean getValue() {
        return PerformanceMode.isEnabled();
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
    public void setObjectValue(Object objectValue) {
        super.setObjectValue(Boolean.TRUE.equals(objectValue)
                || "true".equalsIgnoreCase(String.valueOf(objectValue)));
    }

    @Override
    public boolean applyGlobalValue(Object value) {
        boolean enabled = Boolean.TRUE.equals(value)
                || "true".equalsIgnoreCase(String.valueOf(value));
        boolean saved = AccountSwitchConfig.setPerformanceModeEnabled(enabled);
        super.setObjectValue(saved ? enabled : PerformanceMode.isEnabled());
        return saved;
    }
}
