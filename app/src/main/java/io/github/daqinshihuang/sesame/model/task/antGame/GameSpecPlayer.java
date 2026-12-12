package io.github.daqinshihuang.sesame.model.task.antGame;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Random;

import io.github.daqinshihuang.sesame.hook.AlipayMiniMarkHelper;
import io.github.daqinshihuang.sesame.hook.ApplicationHook;
import io.github.daqinshihuang.sesame.hook.AuthCodeHelper;
import io.github.daqinshihuang.sesame.util.Log;
import io.github.daqinshihuang.sesame.util.TimeUtil;
import io.github.daqinshihuang.sesame.util.idMap.UserIdMap;

/** 使用抓包学习到的 {@link GameSpec} 重放 gamesapi2 任务上报。 */
public final class GameSpecPlayer {

    private static final int CONNECT_TIMEOUT_MS = 5_000;
    private static final int READ_TIMEOUT_MS = 8_000;
    private static final Random RANDOM = new Random();

    private GameSpecPlayer() {
    }

    public static int reportSync(GameSpec spec, String gameType, int eggCount, String channelOverride) {
        if (spec == null || !spec.replaySafe() || eggCount <= 0) {
            return 0;
        }
        String reportUid = UserIdMap.getCurrentUid();
        if (reportUid == null || reportUid.isEmpty()) {
            return 0;
        }
        String token = login(spec);
        if (token == null || token.isEmpty()) {
            Log.error("抓包游戏⚠️登录失败[" + spec.gid + "]，放弃上报");
            return 0;
        }
        int required = Math.max(1, eggCount * Math.max(1, spec.requestsPerEgg));
        int success = 0;
        for (int i = 1; i <= required; i++) {
            if (!reportUid.equals(UserIdMap.getCurrentUid())) {
                Log.record("抓包游戏⚠️账号已切换，停止上报");
                break;
            }
            if (!reportOnce(spec, token, gameType, i, required, channelOverride)) {
                break;
            }
            success++;
            if (i < required) {
                TimeUtil.sleep(1000 + RANDOM.nextInt(2000));
                if (Thread.currentThread().isInterrupted()) {
                    break;
                }
            }
        }
        return success;
    }

    private static String login(GameSpec spec) {
        HttpURLConnection conn = null;
        try {
            String authCode = AuthCodeHelper.getAuthCode(spec.appId);
            if (authCode == null || authCode.isEmpty()) {
                return null;
            }
            String mark = AlipayMiniMarkHelper.getAlipayMiniMark(spec.appId, spec.version);
            String reqId = System.currentTimeMillis() + "_" + (RANDOM.nextInt(350) + 1);
            JSONObject body = new JSONObject();
            body.put("v", spec.version);
            body.put("code", authCode);
            body.put("pf", "zfb");
            body.put("reqId", reqId);
            body.put("gid", spec.gid);
            body.put("version", spec.version);

            conn = open("https://" + GameSpec.DEFAULT_HOST + "/v2/game/login", spec, mark);
            write(conn, body.toString());
            int httpCode = conn.getResponseCode();
            JSONObject res = new JSONObject(read(conn, httpCode));
            if (res.optInt("code") == 1) {
                JSONObject data = res.optJSONObject("data");
                String token = data == null ? "" : data.optString("token", "");
                if (!token.isEmpty()) {
                    return token;
                }
            }
            Log.error("抓包游戏⚠️登录接口返回异常[" + spec.gid + "]#HTTP=" + httpCode
                    + "#code=" + res.optInt("code"));
        } catch (Throwable t) {
            Log.error("抓包游戏🚨登录异常[" + spec.gid + "]#" + t.getClass().getSimpleName());
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
        return null;
    }

    private static boolean reportOnce(GameSpec spec, String token, String gameType, int current, int total,
                                      String channelOverride) {
        HttpURLConnection conn = null;
        try {
            String mark = AlipayMiniMarkHelper.getAlipayMiniMark(spec.appId, spec.version);
            String reqId = System.currentTimeMillis() + "_" + (RANDOM.nextInt(90) + 10);
            JSONObject body = new JSONObject();
            body.put("v", spec.version);
            body.put("version", spec.version);
            body.put("reqId", reqId);
            body.put("gid", spec.gid);
            body.put("action_code", spec.action);
            body.put("action_finish_channel",
                    channelOverride != null && !channelOverride.isEmpty() ? channelOverride : spec.channel);

            conn = open("https://" + GameSpec.DEFAULT_HOST + "/v2/zfb/taskReport", spec, mark);
            conn.setRequestProperty("authorization", token);
            write(conn, body.toString());
            int httpCode = conn.getResponseCode();
            JSONObject res = new JSONObject(read(conn, httpCode));
            if (res.optInt("code") == 1) {
                if (current % Math.max(1, spec.requestsPerEgg) == 0) {
                    Log.i("抓包游戏📈" + gameType + "[" + current + "/" + total + "]");
                }
                return true;
            }
            Log.error("抓包游戏⚠️第" + current + "次上报失败#HTTP=" + httpCode
                    + "#code=" + res.optInt("code"));
        } catch (Throwable t) {
            Log.error("抓包游戏🚨第" + current + "次上报异常#" + t.getClass().getSimpleName());
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
        return false;
    }

    private static HttpURLConnection open(String url, GameSpec spec, String mark) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setRequestMethod("POST");
        conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
        conn.setReadTimeout(READ_TIMEOUT_MS);
        conn.setDoOutput(true);
        conn.setRequestProperty("Content-Type", "application/json");
        conn.setRequestProperty("alipayMiniMark", mark);
        conn.setRequestProperty("User-Agent", dynamicUa());
        conn.setRequestProperty("x-release-type", "ONLINE");
        conn.setRequestProperty("referer", "https://" + spec.appId + ".hybrid.alipay-eco.com/"
                + spec.appId + "/" + spec.version + "/index.html");
        return conn;
    }

    private static void write(HttpURLConnection conn, String body) throws Exception {
        try (OutputStreamWriter writer = new OutputStreamWriter(conn.getOutputStream(), StandardCharsets.UTF_8)) {
            writer.write(body);
        }
    }

    private static String read(HttpURLConnection conn, int httpCode) throws Exception {
        InputStream stream = httpCode >= 200 && httpCode <= 299 ? conn.getInputStream() : conn.getErrorStream();
        if (stream == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                sb.append(line);
            }
        }
        return sb.toString();
    }

    private static String dynamicUa() {
        String systemUa = System.getProperty("http.agent");
        if (systemUa == null || systemUa.isEmpty()) {
            systemUa = "Mozilla/5.0 (Linux; Android 11)";
        }
        String alipayVer = String.valueOf(ApplicationHook.getAlipayVersion());
        return systemUa + " NebulaSDK/1.8.100112 Nebula AliApp(AP/" + alipayVer + ") AlipayClient/" + alipayVer;
    }
}
