/*
 * ===== Sesame-F 能力融合 =====
 * 本文件移植自上游：Xu (Sure-Xu)
 * 原包名：见对应上游仓库（已隔离）
 * 现包名：io.github.daqinshihuang.sesame
 * 说明：保留上游版权与原有能力，仅统一包名、导入与兼容接口。
 */
package io.github.daqinshihuang.sesame.model.task.antGame;

import java.util.Collections;
import java.util.Map;

public final class XjskpSniffer implements IGameSniffer {
    public static final XjskpSniffer INSTANCE = new XjskpSniffer();
    private static final String appId = "2060170000353846";

    private XjskpSniffer() {
    }

    @Override
    public Map<String, String> extract(String url, Map<String, String> headers, String body) {
        if (!url.contains("scgame.com.cn") && !url.contains("hnycgames.cn")) {
            return null;
        }
        String extracted = SnifferRegistry.getInstance().quickExtract("uin", url + body);
        if (extracted == null) {
            extracted = SnifferRegistry.getInstance().quickExtract("AuthUin", url + body);
        }
        if (extracted == null) {
            return null;
        }
        return Collections.singletonMap("uin", extracted);
    }

    @Override
    public String getAppId() {
        return appId;
    }

    @Override
    public String resolveScene(Map<String, String> params, String url, Map<String, String> headers) {
        return SnifferRegistry.getInstance().detectEnvironment(params, url, headers);
    }
}
