package io.github.daqinshihuang.sesame.data;

import io.github.daqinshihuang.sesame.data.modelFieldExt.PerformanceModeBooleanModelField;
import io.github.daqinshihuang.sesame.data.modelFieldExt.PerformanceModeChoiceModelField;

/** 执行强度页的全局字段，顺序即界面顺序。 */
public final class PerformanceModeFields {

    private static final PerformanceModeBooleanModelField ENABLED =
            new PerformanceModeBooleanModelField("performanceModeEnabled", "启用执行强度", false)
                    .setDescription("勾选后按所选档位覆盖全账号、全配置的熔断/冷却/节流设置；不勾选时完全保持现行行为。"
                            + "高档位会显著增加请求频率与账号风控风险");

    private static final PerformanceModeChoiceModelField LEVEL =
            new PerformanceModeChoiceModelField("performanceModeLevel", "执行档位", 0,
                    labels(), descriptions());

    private PerformanceModeFields() {
    }

    private static String[] labels() {
        PerformanceMode.Level[] levels = PerformanceMode.Level.values();
        String[] result = new String[levels.length];
        for (int i = 0; i < levels.length; i++) {
            result[i] = levels[i].getLabel();
        }
        return result;
    }

    private static String[] descriptions() {
        PerformanceMode.Level[] levels = PerformanceMode.Level.values();
        String[] result = new String[levels.length];
        for (int i = 0; i < levels.length; i++) {
            result[i] = levels[i].getDescription();
        }
        return result;
    }

    public static ModelFields getFields() {
        ModelFields fields = new ModelFields();
        fields.addField(ENABLED);
        fields.addField(LEVEL);
        return fields;
    }
}
