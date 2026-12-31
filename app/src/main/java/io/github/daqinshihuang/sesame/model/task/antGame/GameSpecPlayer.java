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
import io.github.daqinshihuang.sesame.util.FileUtil;
import io.github.daqinshihuang.sesame.util.Log;
import io.github.daqinshihuang.sesame.util.TimeUtil;
import io.github.daqinshihuang.sesame.util.idMap.UserIdMap;

import java.io.File;

/** 使用抓包学习到的 {@link GameSpec} 重放 gamesapi2 任务上报。 */
public final class GameSpecPlayer {

    private static final int CONNECT_TIMEOUT_MS = 5_000;
    private static final int READ_TIMEOUT_MS = 8_000;
    private static final Random RANDOM = new Random();
    /** 按 appId 隔离的连续失败熔断。 */
    private static final GameReportPacer PACER = new GameReportPacer();
    private static final String BUDGET_FILE = "game_report_budget.json";
    private static volatile GameReportBudget reportBudget;
    private static volatile String budgetUid;

    private GameSpecPlayer() {
    }

    private static GameReportBudget budget() {
        String uid = UserIdMap.getCurrentUid();
        String key = uid == null ? "" : uid.trim();
        GameReportBudget b = reportBudget;
        if (b != null && key.equals(budgetUid)) {
            return b;
        }
        synchronized (GameSpecPlayer.class) {
            if (reportBudget == null || !key.equals(budgetUid)) {
                budgetUid = key;
                final File dir = key.isEmpty() ? null : FileUtil.getUserConfigDirectoryFile(key);
                final File budgetFile = dir == null ? null : new File(dir, BUDGET_FILE);
                reportBudget = new GameReportBudget(new GameReportBudget.Store() {
                    @Override
                    public String read() {
                        return budgetFile == null ? "" : FileUtil.readFromFile(budgetFile);
                    }

                    @Override
                    public void write(String content) {
                        if (budgetFile != null) {
                            if (!FileUtil.write2File(content, budgetFile)) {
                                io.github.daqinshihuang.sesame.util.Log.error("写盘失败: " + budgetFile.getAbsolutePath());
                            }
                        }
                    }
                }, key, System.currentTimeMillis());
            }
            return reportBudget;
        }
    }

    public static int reportSync(GameSpec spec, String gameType, int eggCount, String channelOverride) {
        if (spec == null || !spec.replaySafe() || eggCount <= 0) {
            return 0;
        }
        String reportUid = UserIdMap.getCurrentUid();
        if (reportUid == null || reportUid.isEmpty()) {
            return 0;
        }
        if (!PACER.allows(spec.appId, System.currentTimeMillis())) {
            Log.record("抓包游戏⚠️[" + spec.gid + "]连续失败熔断中，跳过");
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
            long now = System.currentTimeMillis();
            if (!budget().tryConsume(spec.appId, now)) {
                Log.record("抓包游戏⚠️今日上报已达上限[" + spec.gid + "]，提前结束");
                break;
            }
            long wait = budget().delayBefore(spec.appId, now);
            if (wait > 0) {
                TimeUtil.sleep(wait);
            }
            budget().markRequest(spec.appId, System.currentTimeMillis());
            GameReportResultPolicy.Outcome outcome =
                    reportOnce(spec, token, gameType, i, required, channelOverride);
            PACER.record(spec.appId, outcome, System.currentTimeMillis());
            if (outcome != GameReportResultPolicy.Outcome.SUCCESS) {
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
            String respBody = read(conn, httpCode);
            GameReportResultPolicy.Outcome outcome = GameReportResultPolicy.classify(httpCode, respBody);
            if (outcome == GameReportResultPolicy.Outcome.SUCCESS) {
                JSONObject data = new JSONObject(respBody).optJSONObject("data");
                String token = data == null ? "" : data.optString("token", "");
                if (!token.isEmpty()) {
                    return token;
                }
                Log.error("抓包游戏⚠️登录响应缺少token[" + spec.gid + "]#HTTP=" + httpCode);
            } else {
                Log.error("抓包游戏⚠️登录接口返回异常[" + spec.gid + "]#HTTP=" + httpCode + "#" + outcome);
            }
        } catch (Throwable t) {
            Log.error("抓包游戏🚨登录异常[" + spec.gid + "]#" + t.getClass().getSimpleName());
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
        return null;
    }

    private static GameReportResultPolicy.Outcome reportOnce(GameSpec spec, String token, String gameType,
                                                            int current, int total, String channelOverride) {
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
            String respBody = read(conn, httpCode);
            GameReportResultPolicy.Outcome outcome = GameReportResultPolicy.classify(httpCode, respBody);
            if (outcome == GameReportResultPolicy.Outcome.SUCCESS) {
                if (current % Math.max(1, spec.requestsPerEgg) == 0) {
                    Log.i("抓包游戏📈" + gameType + "[" + current + "/" + total + "]");
                }
                return outcome;
            }
            Log.error("抓包游戏⚠️第" + current + "次上报失败#" + outcome + "#HTTP=" + httpCode);
            return outcome;
        } catch (Throwable t) {
            Log.error("抓包游戏🚨第" + current + "次上报异常#" + t.getClass().getSimpleName());
            return GameReportResultPolicy.Outcome.UNKNOWN;
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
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
