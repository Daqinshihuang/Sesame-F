/*
 * ===== Sesame-F 能力融合 =====
 * 本文件移植自上游：Xu (Sure-Xu)
 * 原包名：见对应上游仓库（已隔离）
 * 现包名：io.github.daqinshihuang.sesame
 * 说明：保留上游版权与原有能力，仅统一包名、导入与兼容接口。
 */
package io.github.daqinshihuang.sesame.model.task.antForest;

import java.util.Collection;
import java.util.List;

public interface EnergyCollectCallback {

    CollectResult collectUserEnergyForWaiting(List<EnergyWaitingTask> tasks);

    void addToTotalCollected(int energyCount);

    long getWaitingCollectDelay();

    void onPreRevalidateProp(String userId, String fromTag);

    void onSmartPropDecision(Collection<EnergyWaitingTask> allWaitingTasks);
}
