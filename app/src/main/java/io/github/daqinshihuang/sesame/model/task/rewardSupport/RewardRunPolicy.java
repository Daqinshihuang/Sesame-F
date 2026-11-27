/*
 * ===== Sesame-F 能力融合 =====
 * 本文件移植自上游：Xu (Sure-Xu)
 * 原包名：见对应上游仓库（已隔离）
 * 现包名：io.github.daqinshihuang.sesame
 * 说明：保留上游版权与原有能力，仅统一包名、导入与兼容接口。
 */
package io.github.daqinshihuang.sesame.model.task.rewardSupport;

import java.util.Objects;

public final class RewardRunPolicy {
    public static boolean mayQuery(long j, long j2) {
        return j >= j2;
    }

    private RewardRunPolicy() {
    }

    public static boolean sameAccount(String str, String str2) {
        return (str == null || str.isEmpty() || !Objects.equals(str, str2)) ? false : true;
    }

    public static boolean mayAttempt(String str, String str2) {
        return (str == null || str.isEmpty() || str.equals(str2)) ? false : true;
    }

    public static boolean mayCheckIn(String str) {
        return "CHECK_IN".equals(str);
    }
}
