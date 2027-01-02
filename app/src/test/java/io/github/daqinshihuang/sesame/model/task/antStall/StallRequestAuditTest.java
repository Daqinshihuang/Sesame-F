package io.github.daqinshihuang.sesame.model.task.antStall;

import static org.junit.Assert.assertEquals;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class StallRequestAuditTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static final String S = "app/src/main/java/io/github/daqinshihuang/sesame/model/task/antStall/";
    private static final String AM = "app/src/main/java/io/github/daqinshihuang/sesame/model/task/antMember/";
    private static final String T = "app/src/test/java/io/github/daqinshihuang/sesame/model/task/antMember/";
    private static final String AT = "app/src/test/java/io/github/daqinshihuang/sesame/model/task/antStall/";

    private static final String[] NEW_CATS = {
            "CAT_STALL_HOME", "CAT_STALL_FRIEND", "CAT_STALL_TASK", "CAT_STALL_SHOP",
            "CAT_STALL_MANURE", "CAT_STALL_HELP", "CAT_STALL_PROJECT", "CAT_STALL_TICKET",
            "CAT_STALL_OTHER"};

    private void write(String relative, String content) throws Exception {
        File file = new File(tmp.getRoot(), relative);
        file.getParentFile().mkdirs();
        Files.write(file.toPath(), content.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    public void emptyBaselineFailsAllChecks() {
        List<StallRequestAudit.Check> checks =
                StallRequestAudit.run(tmp.getRoot().getAbsolutePath());
        int passed = 0;
        for (StallRequestAudit.Check check : checks) {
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
        budget.append("    public static final String CAT_STALL_HOME = \"stall.home\";\n");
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

        write(S + "StallBudget.java", ""
                + "public final class StallBudget {\n"
                + "    private static final String BUDGET_FILE = \"antstall_daily_budget.json\";\n"
                + "    final File dir = key.isEmpty() ? null : FileUtil.getUserConfigDirectoryFile(key);\n"
                + "    budget = new MemberActionBudget(new MemberActionBudget.Store() {});\n"
                + "    public static boolean consume(String category) {\n"
                + "        String flag = StallClock.dayScoped(\"antstall::budget::\" + category, now);\n"
                + "    }\n"
                + "    public static void roll() {}\n"
                + "}\n");

        write(S + "StallRequestGate.java", ""
                + "public final class StallRequestGate {\n"
                + "    private static final int MAX_ROUND_REQUESTS = 160;\n"
                + "    private static final long MIN_INTERVAL_MS = 350L;\n"
                + "    private static final long JITTER_MS = 250L;\n"
                + "    private static final int MAX_CONSECUTIVE_FAILURES = 3;\n"
                + "    private static final int DEFAULT_MAX_ATTEMPTS_PER_KEY = 4;\n"
                + "    private static final MemberRequestGate GATE = new MemberRequestGate(\"antStall\",\n"
                + "            new MemberActionPacer(MAX_ROUND_REQUESTS, MIN_INTERVAL_MS, JITTER_MS, MAX_CONSECUTIVE_FAILURES),\n"
                + "            new MemberLoopGuard(MAX_ROUND_REQUESTS, 20, DEFAULT_MAX_ATTEMPTS_PER_KEY,\n"
                + "                    MAX_CONSECUTIVE_FAILURES, 3),\n"
                + "            StallBudget::consume);\n"
                + "    public static void beginRound() {\n"
                + "        GATE.beginRound();\n"
                + "        StallBudget.roll();\n"
                + "    }\n"
                + "    public static boolean allow(String key, String category) {\n"
                + "        return !GATE.isStopped()\n"
                + "                && GATE.tryRequest(key, maxAttemptsFor(category))\n"
                + "                && (GATE.isCore(key, category) || GATE.consumeBudget(category));\n"
                + "    }\n"
                + "    static int maxAttemptsFor(String category) {\n"
                + "        if (MemberActionBudget.CAT_STALL_TASK.equals(category)) {\n"
                + "            return 24;\n"
                + "        }\n"
                + "        if (MemberActionBudget.CAT_STALL_FRIEND.equals(category)) {\n"
                + "            return 6;\n"
                + "        }\n"
                + "        if (MemberActionBudget.CAT_STALL_PROJECT.equals(category)) {\n"
                + "            return 3;\n"
                + "        }\n"
                + "        return DEFAULT_MAX_ATTEMPTS_PER_KEY;\n"
                + "    }\n"
                + "    public static void record(String raw) {\n"
                + "        GATE.record(toMemberOutcome(StallResultPolicy.classify(new JSONObject(raw))));\n"
                + "    }\n"
                + "    static MemberResultPolicy.Outcome toMemberOutcome(StallResultPolicy.Outcome outcome) {\n"
                + "        switch (outcome) {\n"
                + "            case UNREGISTERED:\n"
                + "                return MemberResultPolicy.Outcome.SUCCESS;\n"
                + "            default:\n"
                + "                return MemberResultPolicy.Outcome.UNKNOWN;\n"
                + "        }\n"
                + "    }\n"
                + "    public static void pause(long interval) {\n"
                + "        if (GATE.isStopped()) {\n"
                + "            return;\n"
                + "        }\n"
                + "        long start = System.currentTimeMillis();\n"
                + "        GATE.sleep();\n"
                + "        long min = Math.max(interval, MIN_INTERVAL_MS);\n"
                + "        long spent = System.currentTimeMillis() - start;\n"
                + "        if (spent < min) {\n"
                + "            TimeUtil.sleep(min - spent);\n"
                + "        }\n"
                + "    }\n"
                + "    public static String stopDetail() { return \"\"; }\n"
                + "}\n");

        write(S + "AntStallRpcCall.java", ""
                + "public class AntStallRpcCall {\n"
                + "    private static String call(String api, String args, String detail) {\n"
                + "        String category = categoryOf(api);\n"
                + "        if (!StallRequestGate.allow(requestKey(api, detail), category)) {\n"
                + "            return null;\n"
                + "        }\n"
                + "        String raw;\n"
                + "        try {\n"
                + "            raw = ApplicationHook.requestString(api, args);\n"
                + "        } catch (Throwable t) {\n"
                + "            StallRequestGate.recordFailure();\n"
                + "            StallRequestGate.sleep();\n"
                + "            return null;\n"
                + "        }\n"
                + "        StallRequestGate.record(raw);\n"
                + "        StallRequestGate.sleep();\n"
                + "        return raw;\n"
                + "    }\n"
                + "    static String categoryOf(String api) {\n"
                + "        if (api.startsWith(\"com.alipay.antstall.self.\")) { return 1; }\n"
                + "        if (api.equals(\"com.alipay.antstall.shop.list\")) { return 1; }\n"
                + "        if (api.equals(\"com.alipay.antstall.friend.home\")) { return 1; }\n"
                + "        if (api.equals(\"com.alipay.antstall.task.list\")) { return 1; }\n"
                + "        if (api.equals(\"com.alipay.antstall.sign.today\")) { return 1; }\n"
                + "        if (api.equals(\"com.alipay.antiep.finishTask\")) { return 1; }\n"
                + "        if (api.equals(\"com.alipay.antiep.receiveTaskAward\")) { return 1; }\n"
                + "        if (api.equals(\"com.alipay.adexchange.ad.facade.xlightPlugin\")) { return 1; }\n"
                + "        if (api.startsWith(\"com.alipay.antstall.user.shop.\")) { return 1; }\n"
                + "        if (api.startsWith(\"com.alipay.antstall.manure.\")) { return 1; }\n"
                + "        if (api.equals(\"com.alipay.antiep.shareP2P\")) { return 1; }\n"
                + "        if (api.startsWith(\"com.alipay.antstall.project.\")) { return 1; }\n"
                + "        if (api.equals(\"com.alipay.antstall.friend.nextTicketFriend\")) { return 1; }\n"
                + "        if (api.equals(\"com.alipay.antstall.friend.paste.ticket\")) { return 1; }\n"
                + "        if (api.equals(\"com.alipay.antstall.rank.coin.donate\")) { return 1; }\n"
                + "        return 1;\n"
                + "    }\n"
                + "    static String requestKey(String api, String detail) { return api; }\n"
                + "}\n");

        StringBuilder main = new StringBuilder("public class AntStall {\n");
        main.append("    @Override\n    public void run() {\n        try {\n");
        main.append("            StallRequestGate.beginRound();\n");
        main.append("            JSONObject selfHome = querySelfHome();\n");
        main.append("            if (selfHome == null || StallRequestGate.isStopped()) {\n                return;\n            }\n");
        for (int i = 0; i < 10; i++) {
            main.append("            if (StallRequestGate.isStopped()) {\n                return;\n            }\n");
        }
        main.append("            StallRequestGate.pause(1000);\n");
        main.append("        } catch (Throwable t) {}\n    }\n");
        main.append("    private static JSONObject parse(String raw) {\n");
        main.append("        if (raw == null || raw.trim().isEmpty()) {\n            return null;\n        }\n");
        main.append("        return new JSONObject(raw);\n    }\n");
        main.append("    private static String querySelfHomeRemote() {\n");
        main.append("        JSONObject jo = parse(AntStallRpcCall.selfHome(\"\"));\n");
        main.append("        if (jo == null || !MessageUtil.checkSuccess(TAG, jo)) {\n            return null;\n        }\n");
        main.append("        return null;\n    }\n");
        main.append("    private Outcome attemptXlightTask(String title) {\n");
        main.append("        JSONObject jo = parse(AntStallRpcCall.xlightPlugin());\n");
        main.append("        if (jo == null) {\n                return Outcome.RETRY;\n            }\n");
        main.append("        return Outcome.UNABLE;\n    }\n");
        main.append("    private void loops() {\n");
        main.append("        for (int i = 0; i < taskModels.length(); i++) {\n");
        main.append("                if (StallRequestGate.isStopped()) {\n                    return;\n                }\n        }\n");
        main.append("        for (Seat seat : seats) {\n            if (StallRequestGate.isStopped()) {\n                return;\n            }\n        }\n");
        main.append("        for (String friendUserId : friendSet) {\n");
        main.append("                if (StallRequestGate.isStopped()) {\n                    return;\n                }\n        }\n");
        main.append("        for (int i = 0; i < 50; i++) {\n");
        main.append("                if (StallRequestGate.isStopped()) {\n                    return;\n                }\n        }\n");
        main.append("        for (int i = 0; i < friendRankList.length(); i++) {\n");
        main.append("                if (StallRequestGate.isStopped()) {\n                    return false;\n                }\n        }\n");
        main.append("        for (int i = 0; i < astProjectVOS.length(); i++) {\n");
        main.append("                if (StallRequestGate.isStopped()) {\n                    return;\n                }\n        }\n");
        main.append("        for (int j = 0; j < jsonArray.length(); j++) {\n");
        main.append("                if (StallRequestGate.isStopped()) {\n                    return Outcome.UNABLE;\n                }\n        }\n");
        main.append("    }\n}\n");
        write(S + "AntStall.java", main.toString());

        write(T + "MemberActionBudgetTest.java",
                "class MemberActionBudgetTest {\n"
                        + "    void t() {\n"
                        + "        assertEquals(243, m.size());\n"
                        + "        MemberActionBudget.CAT_STALL_HOME.getClass();\n"
                        + "        MemberActionBudget.CAT_STALL_FRIEND.getClass();\n"
                        + "        MemberActionBudget.CAT_STALL_TASK.getClass();\n"
                        + "        MemberActionBudget.CAT_STALL_SHOP.getClass();\n"
                        + "        MemberActionBudget.CAT_STALL_MANURE.getClass();\n"
                        + "        MemberActionBudget.CAT_STALL_HELP.getClass();\n"
                        + "        MemberActionBudget.CAT_STALL_PROJECT.getClass();\n"
                        + "        MemberActionBudget.CAT_STALL_TICKET.getClass();\n"
                        + "        MemberActionBudget.CAT_STALL_OTHER.getClass();\n"
                        + "    }\n}\n");

        write(AT + "StallRequestAuditTest.java", "class StallRequestAuditTest {}\n");

        List<StallRequestAudit.Check> checks =
                StallRequestAudit.run(tmp.getRoot().getAbsolutePath());
        int passed = 0;
        StringBuilder failed = new StringBuilder();
        for (StallRequestAudit.Check check : checks) {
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
