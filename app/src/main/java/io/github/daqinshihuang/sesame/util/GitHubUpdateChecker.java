package io.github.daqinshihuang.sesame.util;

import io.github.daqinshihuang.sesame.data.ViewAppInfo;
import io.github.daqinshihuang.sesame.util.Log;
import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;

/**
 * GitHub 更新检测（同步自上游 Sesame-GR v2.0.3）。
 * <p>拉取本仓库（Daqinshihuang/Sesame-F）的最新 Release，与当前版本号比较：
 * 有新版时 {@link ViewAppInfo#setHasUpdate(boolean)} 置位，界面版本号后面提示「有新版」，
 * 「新版下载」直接打开最新通用版 APK 的下载地址，「最近更新」打开最新 Release 页面。
 * <p>版本号形如 {@code 2.1.0-pre.12}：{@code -pre.N} 视为正式版之前的预发布段，
 * 预发布之间按 N 递增比较（pre.11 &lt; pre.12），任何预发布都小于同号正式版。
 */
public final class GitHubUpdateChecker {

    /** 本仓库的 GitHub 地址；发版改仓库时只改这里 */
    private static final String RELEASES_API =
            "https://api.github.com/repos/Daqinshihuang/Sesame-F/releases/latest";

    private static final String FALLBACK_RELEASES_URL =
            "https://github.com/Daqinshihuang/Sesame-F/releases/latest";

    /** 最新 Release 页面；检测成功后填充，供「最近更新」打开 */
    private static volatile String latestReleaseUrl;

    /** 最新通用版 APK 下载地址；检测成功后填充，供「新版下载」打开 */
    private static volatile String latestApkUrl;

    private GitHubUpdateChecker() {
    }

    public static String getLatestReleaseUrl() {
        return latestReleaseUrl;
    }

    public static String getLatestApkUrl() {
        return latestApkUrl;
    }

    /**
     * 后台线程检测更新；发现新版时回调（主线程）让界面刷新提示。
     *
     * @param onUpdated 检测到新版后的回调（在主线程执行）；检测失败不回调
     */
    public static void checkUpdate(final Runnable onUpdated) {
        final String currentVersion = ViewAppInfo.getAppVersion();
        if (currentVersion == null || currentVersion.isEmpty()) {
            return;
        }
        new Thread(() -> {
            try {
                String json = httpGet(RELEASES_API);
                if (json == null) {
                    return;
                }
                JSONObject release = new JSONObject(json);
                String tag = release.optString("tag_name", "");
                if (tag.isEmpty()) {
                    return;
                }
                String latestVersion = tag.startsWith("v") || tag.startsWith("V")
                        ? tag.substring(1) : tag;
                String url = release.optString("html_url", "");
                latestReleaseUrl = url.isEmpty() ? FALLBACK_RELEASES_URL : url;
                latestApkUrl = findUniversalApkUrl(release.optJSONArray("assets"));
                if (!isUpdateAvailable(currentVersion, latestVersion)) {
                    return;
                }
                ViewAppInfo.setHasUpdate(true);
                if (onUpdated != null) {
                    onUpdated.run();
                }
            } catch (Throwable t) {
                Log.error("check update failed: " + t.getMessage());
            }
        }, "check-update").start();
    }

    /**
     * 从 Release 的 Assets 里挑通用版 APK：优先 universal（全架构通用包），
     * 没有就退回任意 apk；一个都没有返回 null。
     */
    private static String findUniversalApkUrl(JSONArray assets) {
        if (assets == null) {
            return null;
        }
        String fallback = null;
        for (int i = 0; i < assets.length(); i++) {
            JSONObject asset = assets.optJSONObject(i);
            if (asset == null) {
                continue;
            }
            String name = asset.optString("name", "");
            String downloadUrl = asset.optString("browser_download_url", "");
            if (downloadUrl.isEmpty() || !name.endsWith(".apk")) {
                continue;
            }
            if (name.contains("universal")) {
                return downloadUrl;
            }
            if (fallback == null) {
                fallback = downloadUrl;
            }
        }
        return fallback;
    }

    /** 当前版本是否落后于最新 Release */
    private static boolean isUpdateAvailable(String currentVersion, String latestVersion) {
        String current = stripV(currentVersion);
        String latest = stripV(latestVersion);
        if (current.isEmpty() || latest.isEmpty()) {
            return false;
        }
        List<Integer> currentParts = parseVersion(current);
        List<Integer> latestParts = parseVersion(latest);
        if (currentParts == null || latestParts == null) {
            return false;
        }
        int length = Math.max(currentParts.size(), latestParts.size());
        for (int i = 0; i < length; i++) {
            int v1 = i < currentParts.size() ? currentParts.get(i) : 0;
            int v2 = i < latestParts.size() ? latestParts.get(i) : 0;
            if (v1 != v2) {
                return v2 > v1;
            }
        }
        return false;
    }

    private static String stripV(String version) {
        String result = version.trim();
        while (result.startsWith("v") || result.startsWith("V")) {
            result = result.substring(1);
        }
        return result;
    }

    /**
     * 把版本号拆成可比较的整数序列：{@code 2.1.0-pre.12} → {@code [2, 1, -1, 0, 12]}。
     * <p>{@code -pre} 段先放一个 -1 标记（任何预发布都小于同号正式版），
     * 再放段内序号，这样 pre.11 &lt; pre.12 &lt; 2.1.0。
     * 无法解析的段按 0 处理；整串无法解析返回 null（视为检测不到更新，不误报）。
     */
    private static List<Integer> parseVersion(String version) {
        List<Integer> parts = new ArrayList<>();
        String[] tokens = version.split("\\.");
        for (String token : tokens) {
            String trimmed = token.trim();
            if (trimmed.isEmpty()) {
                return null;
            }
            int dash = trimmed.indexOf('-');
            if (dash >= 0) {
                String base = trimmed.substring(0, dash);
                String suffix = trimmed.substring(dash + 1);
                if (!base.matches("\\d+") || !suffix.matches("pre\\d*")) {
                    return null;
                }
                parts.add(-1);
                String digits = suffix.length() > 3 ? suffix.substring(3) : "";
                parts.add(digits.isEmpty() ? 0 : Integer.parseInt(digits));
                continue;
            }
            if (!trimmed.matches("\\d+")) {
                return null;
            }
            parts.add(Integer.parseInt(trimmed));
        }
        return parts;
    }

    private static String httpGet(String urlString) throws IOException {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(urlString).openConnection();
            connection.setRequestProperty("Accept", "application/vnd.github+json");
            connection.setConnectTimeout(10_000);
            connection.setReadTimeout(15_000);
            InputStream inputStream = connection.getInputStream();
            try {
                StringBuilder builder = new StringBuilder();
                try (BufferedReader reader = new BufferedReader(
                        new InputStreamReader(inputStream))) {
                    String line;
                    while ((line = reader.readLine()) != null) {
                        builder.append(line);
                    }
                }
                return builder.toString();
            } finally {
                inputStream.close();
            }
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }
}
