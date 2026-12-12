package io.github.daqinshihuang.sesame.model.task.antGame;

import org.json.JSONObject;

/**
 * 从游戏小程序请求里学习到的「登录 + 上报」协议参数。
 * <p>只保存可重建字段，不保存 token、authCode、alipayMiniMark、sign、reqId 或完整请求体。</p>
 */
public class GameSpec {

    public static final String DEFAULT_HOST = "gamesapi2.aslk2018.com";

    public String appId = "";
    public String gid = "";
    public String action = "";
    public String channel = "";
    public String version = "";
    public String host = DEFAULT_HOST;
    public String title = "";
    public int requestsPerEgg = 2;
    public long learnedAt;

    public boolean replaySafe() {
        return hasText(appId) && hasText(gid) && hasText(action) && hasText(version)
                && DEFAULT_HOST.equals(host);
    }

    private static boolean hasText(String value) {
        return value != null && !value.trim().isEmpty();
    }

    public String key() {
        return appId + "|" + gid + "|" + action;
    }

    public JSONObject toJson() {
        JSONObject jo = new JSONObject();
        try {
            jo.put("appId", appId);
            jo.put("gid", gid);
            jo.put("action", action);
            jo.put("channel", channel);
            jo.put("version", version);
            jo.put("host", host);
            jo.put("title", title);
            jo.put("requestsPerEgg", requestsPerEgg);
            jo.put("learnedAt", learnedAt);
        } catch (Throwable ignored) {
        }
        return jo;
    }

    public static GameSpec fromJson(JSONObject jo) {
        if (jo == null) {
            return null;
        }
        GameSpec spec = new GameSpec();
        spec.appId = jo.optString("appId", "").trim();
        spec.gid = jo.optString("gid", "").trim();
        spec.action = jo.optString("action", "").trim();
        spec.channel = jo.optString("channel", "").trim();
        spec.version = jo.optString("version", "").trim();
        spec.host = jo.optString("host", DEFAULT_HOST).trim();
        spec.title = jo.optString("title", "").trim();
        spec.requestsPerEgg = Math.max(1, jo.optInt("requestsPerEgg", 2));
        spec.learnedAt = jo.optLong("learnedAt", 0);
        return spec.replaySafe() ? spec : null;
    }
}
