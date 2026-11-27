/*
 * ===== Sesame-F 能力融合 =====
 * 本文件移植自上游：Xu (Sure-Xu)
 * 原包名：见对应上游仓库（已隔离）
 * 现包名：io.github.daqinshihuang.sesame
 * 说明：保留上游版权与原有能力，仅统一包名、导入与兼容接口。
 */
package io.github.daqinshihuang.sesame.hook;

import java.util.Locale;

final class AccountSwitchPagePolicy {
    private AccountSwitchPagePolicy() {
    }

    static boolean blocksClass(String str, String str2) {
        if (str == null || str.isEmpty() || str.equals(str2)) {
            return false;
        }
        String lowerCase = str.toLowerCase(Locale.ROOT);
        return lowerCase.contains("login") || lowerCase.contains("verifyidentity") || lowerCase.contains("captcha");
    }
}
