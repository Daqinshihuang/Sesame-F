package io.github.daqinshihuang.sesame.model.task.antGame;

import org.json.JSONArray;
import org.json.JSONObject;
import org.json.JSONTokener;

import java.net.URI;
import java.net.URLDecoder;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import io.github.daqinshihuang.sesame.util.Log;
import io.github.daqinshihuang.sesame.util.StringUtil;

/** 从真实游戏流量学习 gamesapi2 的 taskReport 协议。 */
public final class GameCaptureExtractor {

    private static final String TAG = "GameCapture";
    private static final String REPORT_PATH = "/v2/zfb/taskReport";
    private static final int MAX_DEPTH = 5;
    private static final int MAX_CANDIDATES = 16;

    private static final Pattern APP_ID_IN_REFERER = Pattern.compile(
            "https?://([0-9]{8,})\\.hybrid\\.alipay-eco\\.com", Pattern.CASE_INSENSITIVE);

    private GameCaptureExtractor() {
    }

    public static void learn(String url, String body, String context) {
        learn(Collections.singletonList(url), body,
                StringUtil.isEmpty(context) ? Collections.emptyList() : Collections.singletonList(context));
    }

    /**
     * @param urls    本次请求候选 URL
     * @param body    请求体或包含请求体的 JSAPI 参数
     * @param strings 当次请求的可读上下文，用于从 referer 提取 appId
     */
    public static void learn(List<String> urls, String body, List<String> strings) {
        try {
            if (!isTaskReport(urls) || StringUtil.isEmpty(body)) {
                return;
            }
            JSONObject report = findReport(body, 0);
            if (report == null) {
                return;
            }
            String gid = report.optString("gid", "").trim();
            String action = report.optString("action_code", "").trim();
            String version = report.optString("version", "").trim();
            if (version.isEmpty()) {
                version = report.optString("v", "").trim();
            }
            if (gid.isEmpty() || action.isEmpty() || version.isEmpty()) {
                return;
            }
            String appId = report.optString("appId", "").trim();
            if (appId.isEmpty()) {
                appId = appIdFromContext(strings);
            }
            if (appId.isEmpty()) {
                return;
            }
            GameSpec spec = new GameSpec();
            spec.appId = appId;
            spec.gid = gid;
            spec.action = action;
            spec.channel = report.optString("action_finish_channel", "").trim();
            spec.version = version;
            spec.host = GameSpec.DEFAULT_HOST;
            spec.title = gid;
            spec.learnedAt = System.currentTimeMillis();
            GameSpecStore.upsert(spec);
        } catch (Throwable t) {
            Log.i(TAG, "learn skip: " + t.getClass().getSimpleName());
        }
    }

    private static boolean isTaskReport(List<String> urls) {
        if (urls == null) {
            return false;
        }
        for (String url : urls) {
            if (StringUtil.isEmpty(url)) {
                continue;
            }
            try {
                URI uri = new URI(url.trim());
                if ("https".equalsIgnoreCase(uri.getScheme())
                        && GameSpec.DEFAULT_HOST.equalsIgnoreCase(uri.getHost())
                        && REPORT_PATH.equals(uri.getPath())) {
                    return true;
                }
            } catch (Throwable ignored) {
            }
        }
        return false;
    }

    private static JSONObject findReport(String text, int depth) {
        if (text == null || depth > MAX_DEPTH) {
            return null;
        }
        String normalized = text.trim();
        if (normalized.startsWith("data=")) {
            try {
                normalized = URLDecoder.decode(normalized.substring(5), "UTF-8");
            } catch (Throwable ignored) {
            }
        }
        int from = 0;
        for (int count = 0; count < MAX_CANDIDATES && from < normalized.length(); count++) {
            int start = normalized.indexOf('{', from);
            if (start < 0) {
                break;
            }
            try {
                Object value = new JSONTokener(normalized.substring(start)).nextValue();
                JSONObject report = findReport(value, depth + 1);
                if (report != null) {
                    return report;
                }
            } catch (Throwable ignored) {
            }
            from = start + 1;
        }
        return null;
    }

    private static JSONObject findReport(Object value, int depth) {
        if (value == null || depth > MAX_DEPTH) {
            return null;
        }
        if (value instanceof JSONObject) {
            JSONObject jo = (JSONObject) value;
            if (jo.has("gid") && jo.has("action_code")) {
                return jo;
            }
            Iterator<String> keys = jo.keys();
            while (keys.hasNext()) {
                JSONObject report = findReport(jo.opt(keys.next()), depth + 1);
                if (report != null) {
                    return report;
                }
            }
        } else if (value instanceof JSONArray) {
            JSONArray array = (JSONArray) value;
            for (int i = 0; i < array.length(); i++) {
                JSONObject report = findReport(array.opt(i), depth + 1);
                if (report != null) {
                    return report;
                }
            }
        } else if (value instanceof String) {
            String text = (String) value;
            if (text.contains("gid") && text.contains("action_code")) {
                return findReport(text, depth + 1);
            }
        }
        return null;
    }

    private static String appIdFromContext(List<String> strings) {
        if (strings == null) {
            return "";
        }
        for (String value : strings) {
            if (value == null) {
                continue;
            }
            String normalized = value.contains("\\/") ? value.replace("\\/", "/") : value;
            Matcher matcher = APP_ID_IN_REFERER.matcher(normalized);
            if (matcher.find()) {
                return matcher.group(1);
            }
        }
        return "";
    }
}
