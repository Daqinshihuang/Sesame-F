/*
 * ===== Sesame-F 能力融合 =====
 * 本文件移植自上游：Xu (Sure-Xu)
 * 原包名：见对应上游仓库（已隔离）
 * 现包名：io.github.daqinshihuang.sesame
 * 说明：保留上游版权与原有能力，仅统一包名、导入与兼容接口。
 */
package io.github.daqinshihuang.sesame.model.task.videoRewards;

public final class VideoPlaybackEligibility {
    private VideoPlaybackEligibility() {
    }

    public static boolean qualifies(String str, String str2, long j, long j2, long j3) {
        return str != null && str2 != null && !str.isEmpty() && str.equals(str2) && j2 > 0 && j >= 0 && j3 >= 0 && j >= Math.min(j2, j3) && j <= j2 + 2000;
    }
}
