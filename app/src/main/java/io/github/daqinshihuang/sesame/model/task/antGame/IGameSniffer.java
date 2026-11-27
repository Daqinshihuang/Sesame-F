/*
 * ===== Sesame-F 能力融合 =====
 * 本文件移植自上游：Xu (Sure-Xu)
 * 原包名：见对应上游仓库（已隔离）
 * 现包名：io.github.daqinshihuang.sesame
 * 说明：保留上游版权与原有能力，仅统一包名、导入与兼容接口。
 */
package io.github.daqinshihuang.sesame.model.task.antGame;

import java.util.Map;

public interface IGameSniffer {
    Map<String, String> extract(String url, Map<String, String> headers, String body);

    String getAppId();

    String resolveScene(Map<String, String> params, String url, Map<String, String> headers);
}
