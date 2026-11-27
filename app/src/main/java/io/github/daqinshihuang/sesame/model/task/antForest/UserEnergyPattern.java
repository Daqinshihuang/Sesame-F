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
public class UserEnergyPattern {

    private final String userId;
    private final double collectSuccessRate;
    private final long avgResponseTime;
    private final long lastCollectTime;
    private final boolean isActiveUser;

    public UserEnergyPattern(String userId, double collectSuccessRate, long avgResponseTime, long lastCollectTime, boolean isActiveUser) {
        this.userId = userId;
        this.collectSuccessRate = collectSuccessRate;
        this.avgResponseTime = avgResponseTime;
        this.lastCollectTime = lastCollectTime;
        this.isActiveUser = isActiveUser;
    }

    public UserEnergyPattern copy(String userId, double collectSuccessRate, long avgResponseTime, long lastCollectTime, boolean isActiveUser) {
        return new UserEnergyPattern(userId, collectSuccessRate, avgResponseTime, lastCollectTime, isActiveUser);
    }
}
