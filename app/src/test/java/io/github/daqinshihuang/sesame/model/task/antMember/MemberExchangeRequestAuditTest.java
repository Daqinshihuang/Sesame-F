package io.github.daqinshihuang.sesame.model.task.antMember;

import static org.junit.Assert.assertEquals;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class MemberExchangeRequestAuditTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static final String J = "app/src/main/java/io/github/daqinshihuang/sesame/model/task/antMember/";
    private static final String T = "app/src/test/java/io/github/daqinshihuang/sesame/model/task/antMember/";

    private static final String[] NEW_CATS = {
            "CAT_EXCHANGE_BROWSE", "CAT_EXCHANGE_DETAIL", "CAT_EXCHANGE_SEARCH",
            "CAT_EXCHANGE_BALANCE", "CAT_EXCHANGE_ACTION", "CAT_EXCHANGE_SECKILL"};

    private void write(String relative, String content) throws Exception {
        File file = new File(tmp.getRoot(), relative);
        file.getParentFile().mkdirs();
        Files.write(file.toPath(), content.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    public void emptyBaselineFailsAllChecks() {
        List<MemberExchangeRequestAudit.Check> checks =
                MemberExchangeRequestAudit.run(tmp.getRoot().getAbsolutePath());
        int passed = 0;
        for (MemberExchangeRequestAudit.Check check : checks) {
            if (check.pass) {
                passed++;
            }
        }
        assertEquals(0, passed);
        assertEquals(13, checks.size());
    }

    @Test
    public void patchedTreePassesAllChecks() throws Exception {
        StringBuilder budget = new StringBuilder("public final class MemberActionBudget {\n");
        for (String c : NEW_CATS) {
            budget.append("    public static final String ").append(c).append(" = \"x\";\n");
        }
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
        write(J + "MemberActionBudget.java", budget.toString());

        String exchange = ""
                + "public class AntMemberExchange {\n"
                + "    private static final MemberRequestGate GATE = new MemberRequestGate(\"memberExchange\",\n"
                + "            BaseAntMember::consumeBudget);\n"
                + "    private static final MemberRequestGate STOCK_GATE = new MemberRequestGate(\"memberExchangeStock\",\n"
                + "            BaseAntMember::consumeBudget);\n"
                + "    private static final MemberRequestGate SECKILL_GATE = new MemberRequestGate(\"memberExchangeSecKill\",\n"
                + "            new MemberActionPacer(400, 0L, 0L, 6), BaseAntMember::consumeBudget);\n"
                + "    private static String rpc(String category, String key, int maxAttempts,\n"
                + "                              boolean pace, boolean itemAction, Supplier<String> call) {\n"
                + "        if (GATE.isStopped()) {\n"
                + "            return null;\n"
                + "        }\n"
                + "        if (key == null) {\n"
                + "            if (!GATE.tryRequest()) {\n"
                + "                return null;\n"
                + "            }\n"
                + "        } else if (!GATE.tryRequest(key, maxAttempts)) {\n"
                + "            return null;\n"
                + "        }\n"
                + "        if (!GATE.consumeBudget(category)) {\n"
                + "            return null;\n"
                + "        }\n"
                + "        String raw = null;\n"
                + "        try {\n"
                + "            raw = call.get();\n"
                + "        } catch (Throwable t) {\n"
                + "            GATE.record(MemberResultPolicy.Outcome.RETRYABLE);\n"
                + "        }\n"
                + "        JSONObject jo = parse(raw);\n"
                + "        if (itemAction) {\n"
                + "            recordItemOutcome(GATE, jo);\n"
                + "        } else {\n"
                + "            GATE.record(jo);\n"
                + "        }\n"
                + "        if (pace) {\n"
                + "            GATE.sleep();\n"
                + "        }\n"
                + "        return raw;\n"
                + "    }\n"
                + "    private static String rpcItem(String category, String key, int maxAttempts, Supplier<String> call) {\n"
                + "        return rpc(category, key, maxAttempts, true, true, call);\n"
                + "    }\n"
                + "    private static String rpcUrgent(String category, Supplier<String> call) {\n"
                + "        return rpc(category, null, 0, false, false, call);\n"
                + "    }\n"
                + "    private static String stockRpc(String key, int maxAttempts, Supplier<String> call) {\n"
                + "        String raw = call.get();\n"
                + "        STOCK_GATE.record(parse(raw));\n"
                + "        STOCK_GATE.sleep();\n"
                + "        return raw;\n"
                + "    }\n"
                + "    private static JSONObject secKillRpc(SecKillCandidate candidate, String strategyType) {\n"
                + "        if (SECKILL_GATE.isStopped()\n"
                + "                || !SECKILL_GATE.tryRequest(\"shot:\" + candidate.benefitId, SECKILL_MAX_ATTEMPTS_PER_TARGET)\n"
                + "                || !SECKILL_GATE.consumeBudget(MemberActionBudget.CAT_EXCHANGE_SECKILL)) {\n"
                + "            return null;\n"
                + "        }\n"
                + "        recordItemOutcome(SECKILL_GATE, jo);\n"
                + "        return jo;\n"
                + "    }\n"
                + "    private static void recordItemOutcome(MemberRequestGate gate, JSONObject jo) {\n"
                + "        switch (MemberResultPolicy.classify(jo)) {\n"
                + "            case QUOTA_LIMIT:\n"
                + "            case TERMINAL:\n"
                + "            case UNSUPPORTED:\n"
                + "                gate.record(MemberResultPolicy.Outcome.ALREADY_DONE);\n"
                + "                break;\n"
                + "        }\n"
                + "    }\n"
                + "    private static void beginSecKillRound(int hour) {\n"
                + "        SECKILL_GATE.beginRound();\n"
                + "    }\n"
                + "    public static void fetchDynamicBenefits() {\n"
                + "        try {\n"
                + "            GATE.beginRound();\n"
                + "            rpc(MemberActionBudget.CAT_EXCHANGE_BROWSE, \"naviFlow\", 4, x);\n"
                + "            rpc(MemberActionBudget.CAT_EXCHANGE_BROWSE,\n"
                + "                                        \"zone:\" + deliveryId, 4, x);\n"
                + "            rpc(MemberActionBudget.CAT_EXCHANGE_SEARCH, x, 4, x);\n"
                + "            for (String benefitId : HOT_BENEFIT_IDS) {\n"
                + "                if (GATE.isStopped()) {\n"
                + "                    break;\n"
                + "                }\n"
                + "            }\n"
                + "            for (String keyword : SEARCH_KEYWORDS) {\n"
                + "                if (GATE.isStopped()) {\n"
                + "                    break;\n"
                + "                }\n"
                + "            }\n"
                + "        }\n"
                + "    }\n"
                + "    public static int crawlShandieZoneByDeliveryId(String deliveryId, int pages) {\n"
                + "        rpc(MemberActionBudget.CAT_EXCHANGE_BROWSE,\n"
                + "                        \"shandie:\" + deliveryId + \":\" + pageNum, 4, x);\n"
                + "                if (jo == null || !jo.optBoolean(\"success\", false)) {\n"
                + "                    break;\n"
                + "                }\n"
                + "    }\n"
                + "    public static int exchangeSingleTarget(String name, int pointBalance, int executeInterval) {\n"
                + "        try {\n"
                + "            GATE.beginRound();\n"
                + "            String actionCategory = Boolean.TRUE.equals(MANUAL_ROUND.get())\n"
                + "                    ? MemberActionBudget.CAT_EXCHANGE_MANUAL : MemberActionBudget.CAT_EXCHANGE_ACTION;\n"
                + "            rpcItem(actionCategory,\n"
                + "                    \"exchange:\" + exchangeBenefitId, 3, x);\n"
                + "            rpcItem(actionCategory,\n"
                + "                        \"exchangeFallback:\" + exchangeBenefitId, 3, x);\n"
                + "        }\n"
                + "    }\n"
                + "    private static int queryPointBalance(boolean pace) {\n"
                + "        String raw = pace\n"
                + "                    ? rpc(MemberActionBudget.CAT_EXCHANGE_BALANCE, \"balance\", 60, AntMemberRpcCall::queryMemberInfo)\n"
                + "                    : rpcUrgent(MemberActionBudget.CAT_EXCHANGE_BALANCE, AntMemberRpcCall::queryMemberInfo);\n"
                + "    }\n"
                + "    private static int startMixedPayment(String name, String benefitId, String itemId, int point, int pointBalance) {\n"
                + "        JSONObject jo = parse(rpc(MemberActionBudget.CAT_EXCHANGE_DETAIL,\n"
                + "                    \"mixedDetail:\" + benefitId, 3, x));\n"
                + "    }\n"
                + "    public static void selfTest() {\n"
                + "        try {\n"
                + "            GATE.beginRound();\n"
                + "        }\n"
                + "    }\n"
                + "    public static void searchBenefitByName(String keyword) {\n"
                + "        try {\n"
                + "            if (keyword == null || keyword.trim().isEmpty()) {\n"
                + "                return;\n"
                + "            }\n"
                + "            GATE.beginRound();\n"
                + "        }\n"
                + "    }\n"
                + "    private static GrantOutcome verifyGrant(String label, int point, int beforeBalance, JSONObject jo,\n"
                + "                                            boolean pace) {\n"
                + "    }\n"
                + "    private static void calibrateServerClock() {\n"
                + "        rpc(MemberActionBudget.CAT_EXCHANGE_BALANCE, \"calibrate\", 30, x);\n"
                + "    }\n"
                + "    private static void doBurstExchange(int hour, long offsetMs) {\n"
                + "        try {\n"
                + "            boolean finalPass = offsetMs >= SEC_KILL_RETRY_WINDOW_MS;\n"
                + "            beginSecKillRound(hour);\n"
                + "            secKillPointBalance = queryPointBalance(false);\n"
                + "            if (offsetMs == 0 && todo.size() > 1 && !SECKILL_GATE.isStopped()) {\n"
                + "            }\n"
                + "            if (secKillRiskHour == hour || SECKILL_GATE.isStopped()) {\n"
                + "            }\n"
                + "        }\n"
                + "    }\n"
                + "    private static int secKillExchange(int hour, SecKillCandidate candidate, java.util.Map<String, Integer> codes) {\n"
                + "        JSONObject jo = secKillRpc(candidate, candidate.strategyType);\n"
                + "        JSONObject jo2 = secKillRpc(candidate, \"POINT_CASH_PAY\");\n"
                + "        return 0;\n"
                + "    }\n"
                + "    private static void spinUntil(long targetMillis) {\n"
                + "        Thread.sleep(remain - 20);\n"
                + "        while (System.currentTimeMillis() < targetMillis) {\n"
                + "            Thread.yield();\n"
                + "        }\n"
                + "    }\n"
                + "    private static void executeSecKill(int targetHour, long offset, long execTime) {\n"
                + "        long fireLocal = ServerClockSync.localFireMillis(execTime, serverOffsetMs,\n"
                + "                serverOffsetKnown, serverOffsetSyncedAt);\n"
                + "        spinUntil(fireLocal);\n"
                + "    }\n"
                + "    private static int refreshStockForHour(int hour) {\n"
                + "        int done = 0;\n"
                + "        try {\n"
                + "            STOCK_GATE.beginRound();\n"
                + "            for (String benefitId : ids) {\n"
                + "                if (STOCK_GATE.isStopped()) {\n"
                + "                    break;\n"
                + "                }\n"
                + "                String raw = stockRpc(\"detail:\" + benefitId, 2, x);\n"
                + "            }\n"
                + "        }\n"
                + "    }\n"
                + "    private static void refreshStockWindow(long targetMillis) {\n"
                + "        Thread.sleep(wait);\n"
                + "        Thread.sleep(Math.min(interval, left));\n"
                + "    }\n"
                + "}\n";
        write(J + "AntMemberExchange.java", exchange);

        write(T + "MemberActionBudgetTest.java",
                "class MemberActionBudgetTest {\n"
                        + "    void t() {\n"
                        + "        MemberActionBudget.CAT_EXCHANGE_BROWSE.getClass();\n"
                        + "        MemberActionBudget.CAT_EXCHANGE_DETAIL.getClass();\n"
                        + "        MemberActionBudget.CAT_EXCHANGE_SEARCH.getClass();\n"
                        + "        MemberActionBudget.CAT_EXCHANGE_BALANCE.getClass();\n"
                        + "        MemberActionBudget.CAT_EXCHANGE_ACTION.getClass();\n"
                        + "        MemberActionBudget.CAT_EXCHANGE_SECKILL.getClass();\n"
                        + "    }\n"
                        + "}\n");
        write(T + "MemberExchangeRequestAuditTest.java", "class MemberExchangeRequestAuditTest {}\n");

        List<MemberExchangeRequestAudit.Check> checks =
                MemberExchangeRequestAudit.run(tmp.getRoot().getAbsolutePath());
        int passed = 0;
        StringBuilder failed = new StringBuilder();
        for (MemberExchangeRequestAudit.Check check : checks) {
            if (check.pass) {
                passed++;
            } else {
                failed.append(check.name).append(" | ").append(check.detail).append('\n');
            }
        }
        assertEquals(failed.toString(), 13, passed);
        assertEquals(13, checks.size());
    }
}
