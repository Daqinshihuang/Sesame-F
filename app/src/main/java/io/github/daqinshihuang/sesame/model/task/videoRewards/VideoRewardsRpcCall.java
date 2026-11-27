/*
 * ===== Sesame-F 能力融合 =====
 * 本文件移植自上游：Xu (Sure-Xu)
 * 原包名：见对应上游仓库（已隔离）
 * 现包名：io.github.daqinshihuang.sesame
 * 说明：保留上游版权与原有能力，仅统一包名、导入与兼容接口。
 */
package io.github.daqinshihuang.sesame.model.task.videoRewards;

import io.github.daqinshihuang.sesame.hook.ApplicationHook;

public final class VideoRewardsRpcCall {
    private VideoRewardsRpcCall() {
    }

    public static String queryWallet() {
        return ApplicationHook.requestString("alipay.content.interact.task.wallet.v2", "[{\"pageIndex\":1,\"pageSize\":10,\"walletTab\":\"available\"}]", 1, -1);
    }

    public static String reserve() {
        return ApplicationHook.requestString("alipay.content.interact.task.reserve", "[{\"sourcePage\":\"\",\"taskType\":\"reserve\"}]", 1, -1);
    }
}
