package io.github.daqinshihuang.sesame.model.task.goldenbeans;

import static org.junit.Assert.assertEquals;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class GoldenBeansRequestAuditTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static final String J = "app/src/main/java/io/github/daqinshihuang/sesame/model/task/goldenbeans/";
    private static final String AM = "app/src/main/java/io/github/daqinshihuang/sesame/model/task/antMember/";
    private static final String T = "app/src/test/java/io/github/daqinshihuang/sesame/model/task/antMember/";

    private static final String[] NEW_CATS = {
            "CAT_GB_HOME", "CAT_GB_SIGN", "CAT_GB_POPUP", "CAT_GB_TASK", "CAT_GB_GAME",
            "CAT_GB_MINER", "CAT_GB_EXCHANGE", "CAT_GB_MALL_QUERY", "CAT_GB_MALL_ACTION"};

    private void write(String relative, String content) throws Exception {
        File file = new File(tmp.getRoot(), relative);
        file.getParentFile().mkdirs();
        Files.write(file.toPath(), content.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    public void emptyBaselineFailsAllChecks() {
        List<GoldenBeansRequestAudit.Check> checks =
                GoldenBeansRequestAudit.run(tmp.getRoot().getAbsolutePath());
        int passed = 0;
        for (GoldenBeansRequestAudit.Check check : checks) {
            if (check.pass) {
                passed++;
            }
        }
        assertEquals(0, passed);
        assertEquals(12, checks.size());
    }

    @Test
    public void patchedTreePassesAllChecks() throws Exception {
        StringBuilder budget = new StringBuilder("public final class MemberActionBudget {\n");
        for (String c : NEW_CATS) {
            budget.append("    public static final String ").append(c).append(" = \"x\";\n");
        }
        budget.append("    public static final String CAT_GB_MALL_ACTION = \"gb.mall.action\";\n");
        budget.append("    Map<String, Integer> defaultLimits() { Map<String, Integer> m = new LinkedHashMap<>();\n");
        for (String c : NEW_CATS) {
            budget.append("        m.put(").append(c).append(", 100);\n");
        }
        budget.append("        return m; }\n");
        budget.append("    public static String label(String category) { String cat = norm(category);\n");
        for (String c : NEW_CATS) {
            budget.append("        if (").append(c).append(".equals(cat)) { return \"x\"; }\n");
        }
        budget.append("        return cat; }\n}\n");
        write(AM + "MemberActionBudget.java", budget.toString());

        write(J + "GoldenBeansBudget.java", ""
                + "public final class GoldenBeansBudget {\n"
                + "    private static final String BUDGET_FILE = \"goldenbeans_daily_budget.json\";\n"
                + "    final File dir = key.isEmpty() ? null : FileUtil.getUserConfigDirectoryFile(key);\n"
                + "    budget = new MemberActionBudget(new MemberActionBudget.Store() {});\n"
                + "    public static boolean consume(String category) {\n"
                + "        if (!ok && !GoldenBeansSupport.hasFlagToday(\"goldenBeans::budget::\" + category)) {}\n"
                + "    }\n"
                + "    public static void roll() {}\n"
                + "}\n");

        write(J + "GoldenBeansRequestGate.java", ""
                + "public final class GoldenBeansRequestGate {\n"
                + "    private static final int MAX_ROUND_REQUESTS = 120;\n"
                + "    private static final long MIN_INTERVAL_MS = 500L;\n"
                + "    private static final long JITTER_MS = 300L;\n"
                + "    private static final int MAX_CONSECUTIVE_FAILURES = 3;\n"
                + "    private static final int DEFAULT_MAX_ATTEMPTS_PER_KEY = 8;\n"
                + "    private static final MemberRequestGate GATE = new MemberRequestGate(\"goldenBeans\",\n"
                + "            new MemberActionPacer(MAX_ROUND_REQUESTS, MIN_INTERVAL_MS, JITTER_MS, MAX_CONSECUTIVE_FAILURES),\n"
                + "            new MemberLoopGuard(MAX_ROUND_REQUESTS, 12, DEFAULT_MAX_ATTEMPTS_PER_KEY,\n"
                + "                    MAX_CONSECUTIVE_FAILURES, 3),\n"
                + "            GoldenBeansBudget::consume);\n"
                + "    public static void beginRound() {\n"
                + "        GATE.beginRound();\n"
                + "        GoldenBeansBudget.roll();\n"
                + "    }\n"
                + "    public static boolean allow(String key, String category) {\n"
                + "        return !GATE.isStopped()\n"
                + "                && GATE.tryRequest(key, maxAttemptsFor(category))\n"
                + "                && GATE.consumeBudget(category);\n"
                + "    }\n"
                + "    static int maxAttemptsFor(String category) {\n"
                + "        if (MemberActionBudget.CAT_GB_HOME.equals(category)) {\n"
                + "            return MAX_ROUND_REQUESTS;\n"
                + "        }\n"
                + "        if (MemberActionBudget.CAT_GB_MALL_ACTION.equals(category)) {\n"
                + "            return 16;\n"
                + "        }\n"
                + "        return DEFAULT_MAX_ATTEMPTS_PER_KEY;\n"
                + "    }\n"
                + "    public static void record(String raw) {\n"
                + "        GATE.recordText(raw);\n"
                + "    }\n"
                + "    public static void recordFailure() {\n"
                + "        GATE.record(MemberResultPolicy.Outcome.RETRYABLE);\n"
                + "    }\n"
                + "    public static void pause(int interval) {\n"
                + "        if (GATE.isStopped()) {\n"
                + "            return;\n"
                + "        }\n"
                + "        long start = System.currentTimeMillis();\n"
                + "        GATE.sleep();\n"
                + "        long min = Math.max(interval, 500);\n"
                + "        long spent = System.currentTimeMillis() - start;\n"
                + "        if (spent < min) {\n"
                + "            TimeUtil.sleep(min - spent);\n"
                + "        }\n"
                + "    }\n"
                + "    public static String stopDetail() { return \"\"; }\n"
                + "}\n");

        write(J + "goldenbeansRpcCall.java", ""
                + "public class goldenbeansRpcCall {\n"
                + "    private static String request(String method, JSONObject data) {\n"
                + "        String category = categoryOf(method);\n"
                + "        if (!GoldenBeansRequestGate.allow(requestKey(method, data), category)) {\n"
                + "            return null;\n"
                + "        }\n"
                + "        String raw = null;\n"
                + "        try {\n"
                + "            raw = ApplicationHook.requestString(method, new JSONArray().put(data).toString());\n"
                + "        } catch (Throwable t) {\n"
                + "            GoldenBeansRequestGate.recordFailure();\n"
                + "            GoldenBeansRequestGate.sleep();\n"
                + "            return null;\n"
                + "        }\n"
                + "        GoldenBeansRequestGate.record(raw);\n"
                + "        GoldenBeansRequestGate.sleep();\n"
                + "        return raw;\n"
                + "    }\n"
                + "    static String categoryOf(String method) {\n"
                + "        switch (method) {\n"
                + "            case \"com.alipay.goldenbean.sign\": return 1;\n"
                + "            case \"com.alipay.goldenbean.trigger\": return 1;\n"
                + "            case \"com.alipay.antieptask.finishTaskantorchard\":\n"
                + "            case \"com.alipay.antieptask.receiveTaskAwardantorchard\": return 1;\n"
                + "            case \"com.alipay.charitygamecenter.queryGameList\":\n"
                + "            case \"com.alipay.charitygamecenter.drawGameCenterAward\": return 1;\n"
                + "            case \"com.alipay.goldenbean.miner.index\":\n"
                + "            case \"com.alipay.goldenbean.miner.grab\": return 1;\n"
                + "            case \"com.alipay.goldenbean.manureExchange\": return 1;\n"
                + "            case \"com.alipay.antiep.itemList\":\n"
                + "            case \"com.alipay.antcommonweal.exchange.h5.queryExchangeOrders\": return 1;\n"
                + "            case \"com.alipay.antcommonweal.exchange.h5.exchangeBenefit\": return 1;\n"
                + "            default: return 1;\n"
                + "        }\n"
                + "    }\n"
                + "    static String requestKey(String method, JSONObject data) {\n"
                + "        String detail = data.optString(\"taskId\", \"\");\n"
                + "        if (detail.isEmpty()) { detail = data.optString(\"signKey\", \"\"); }\n"
                + "        if (detail.isEmpty()) { detail = data.optString(\"spuId\", \"\"); }\n"
                + "        if (detail.isEmpty()) { detail = data.optString(\"grabResult\", \"\"); }\n"
                + "        org.json.JSONArray syncTypes = data.optJSONArray(\"syncTypeList\");\n"
                + "        return detail;\n"
                + "    }\n"
                + "    public static String doFarmTask(String bizKey, String taskSceneCode) throws Exception {\n"
                + "        if (!GoldenBeansRequestGate.allow(\"doFarmTask:\" + bizKey, MemberActionBudget.CAT_GB_TASK)) {\n"
                + "            return null;\n"
                + "        }\n"
                + "        raw = TaskAlternative.request(bizKey, taskSceneCode, VERSION, taskSceneCode);\n"
                + "        GoldenBeansRequestGate.record(raw);\n"
                + "        GoldenBeansRequestGate.sleep();\n"
                + "        return raw;\n"
                + "    }\n"
                + "}\n");

        write(J + "GoldenBeansSupport.java", ""
                + "public final class GoldenBeansSupport {\n"
                + "    public static void pause(int interval) {\n"
                + "        GoldenBeansRequestGate.pause(interval);\n"
                + "    }\n"
                + "}\n");

        write(J + "goldenbeans.java", ""
                + "public class goldenbeans {\n"
                + "    public void run() {\n"
                + "        try {\n"
                + "            GoldenBeansRequestGate.beginRound();\n"
                + "        }\n"
                + "    }\n"
                + "}\n");

        write(J + "GoldenBeansTasks.java", ""
                + "public final class GoldenBeansTasks {\n"
                + "    for (int i = 0; i < taskList.length(); i++) {\n"
                + "                if (GoldenBeansRequestGate.isStopped()) {\n"
                + "                    // 风控 / 上限 / 连续失败 / 单轮预算耗尽：停本轮剩余任务，下轮再续\n"
                + "                    unresolved = true;\n"
                + "                    break;\n"
                + "                }\n"
                + "    for (int cnt = 0; cnt < remain; cnt++) {\n"
                + "                        if (GoldenBeansRequestGate.isStopped()) {\n"
                + "                            unresolved = true;\n"
                + "                            break;\n"
                + "                        }\n"
                + "            for (GoldenBeansEntry entry : GoldenBeansEntry.ALL) {\n"
                + "                if (GoldenBeansRequestGate.isStopped()) {\n"
                + "                    break;\n"
                + "                }\n"
                + "}\n");

        write(J + "GoldenBeansGameCenter.java", ""
                + "public final class GoldenBeansGameCenter {\n"
                + "    for (int round = 0; round < MAX_ROUND; round++) {\n"
                + "                if (GoldenBeansRequestGate.isStopped()) {\n"
                + "                    Log.record(\"金豆乐园⏸️请求闸门熔断[\" + GoldenBeansRequestGate.stopDetail()\n"
                + "                            + \"]#本轮停止推进\");\n"
                + "                    return false;\n"
                + "                }\n"
                + "}\n");

        write(J + "GoldenBeansMall.java", ""
                + "public final class GoldenBeansMall {\n"
                + "                if (GoldenBeansRequestGate.isStopped()) {\n"
                + "                    Log.record(\"金豆商城⏸️请求闸门熔断[\" + GoldenBeansRequestGate.stopDetail()\n"
                + "                            + \"]#本轮剩余兑换跳过\");\n"
                + "                }\n"
                + "}\n");

        write(J + "GoldenBeansMiner.java", ""
                + "public final class GoldenBeansMiner {\n"
                + "            while (canGrab && remainingTimes > 0 && !GoldenBeansRequestGate.isStopped()) {\n"
                + "}\n");

        write(J + "GoldenBeansExchange.java", ""
                + "public final class GoldenBeansExchange {\n"
                + "    public static void exchangeManure(int interval, int dailyLimit) {\n"
                + "        try {\n"
                + "            if (GoldenBeansRequestGate.isStopped()) {\n"
                + "                return;\n"
                + "            }\n"
                + "        }\n"
                + "    }\n"
                + "    public static void exchangeSesame(int interval, int dailyBeanLimit, int reserveManure) {\n"
                + "        try {\n"
                + "            if (GoldenBeansRequestGate.isStopped()) {\n"
                + "                return;\n"
                + "            }\n"
                + "        }\n"
                + "    }\n"
                + "}\n");

        write(T + "MemberActionBudgetTest.java",
                "class MemberActionBudgetTest {\n"
                        + "    void t() {\n"
                        + "        assertEquals(241, m.size());\n"
                        + "        MemberActionBudget.CAT_GB_HOME.getClass();\n"
                        + "        MemberActionBudget.CAT_GB_SIGN.getClass();\n"
                        + "        MemberActionBudget.CAT_GB_POPUP.getClass();\n"
                        + "        MemberActionBudget.CAT_GB_TASK.getClass();\n"
                        + "        MemberActionBudget.CAT_GB_GAME.getClass();\n"
                        + "        MemberActionBudget.CAT_GB_MINER.getClass();\n"
                        + "        MemberActionBudget.CAT_GB_EXCHANGE.getClass();\n"
                        + "        MemberActionBudget.CAT_GB_MALL_QUERY.getClass();\n"
                        + "        MemberActionBudget.CAT_GB_MALL_ACTION.getClass();\n"
                        + "    }\n"
                        + "}\n");

        write("app/src/test/java/io/github/daqinshihuang/sesame/model/task/goldenbeans/GoldenBeansRequestAuditTest.java",
                "class GoldenBeansRequestAuditTest {}\n");

        List<GoldenBeansRequestAudit.Check> checks =
                GoldenBeansRequestAudit.run(tmp.getRoot().getAbsolutePath());
        int passed = 0;
        StringBuilder failed = new StringBuilder();
        for (GoldenBeansRequestAudit.Check check : checks) {
            if (check.pass) {
                passed++;
            } else {
                failed.append(check.name).append(" | ").append(check.detail).append('\n');
            }
        }
        assertEquals(failed.toString(), 12, passed);
        assertEquals(12, checks.size());
    }
}
