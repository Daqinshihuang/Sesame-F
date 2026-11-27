/*
 * ===== Sesame-F 能力融合 =====
 * 本文件移植自上游：Xu (Sure-Xu)
 * 原包名：见对应上游仓库（已隔离）
 * 现包名：io.github.daqinshihuang.sesame
 * 说明：保留上游版权与原有能力，仅统一包名、导入与兼容接口。
 */
package io.github.daqinshihuang.sesame.model.task.antForest;

import lombok.Getter;

@Getter
public class CollectResult {

    private final boolean success;
    private final int energyCount;
    private final String error;

    public CollectResult(boolean success, int energyCount, String error) {
        this.success = success;
        this.energyCount = energyCount;
        this.error = error;
    }

    public static CollectResult success(int energyCount) {
        return new CollectResult(true, energyCount, null);
    }

    public static CollectResult failure(String error) {
        return new CollectResult(false, 0, error);
    }
}
