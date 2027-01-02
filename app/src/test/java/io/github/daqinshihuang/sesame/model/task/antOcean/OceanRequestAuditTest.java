package io.github.daqinshihuang.sesame.model.task.antOcean;

import static org.junit.Assert.assertEquals;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class OceanRequestAuditTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static final String S = "app/src/main/java/io/github/daqinshihuang/sesame/model/task/antOcean/";
    private static final String AM = "app/src/main/java/io/github/daqinshihuang/sesame/model/task/antMember/";
    private static final String T = "app/src/test/java/io/github/daqinshihuang/sesame/model/task/antMember/";
    private static final String AT = "app/src/test/java/io/github/daqinshihuang/sesame/model/task/antOcean/";

    private static final String[] NEW_CATS = {
            "CAT_OCEAN_HOME", "CAT_OCEAN_FRIEND", "CAT_OCEAN_TASK", "CAT_OCEAN_REPLICA",
            "CAT_OCEAN_PROP", "CAT_OCEAN_ANSWER", "CAT_OCEAN_ANTFISH", "CAT_OCEAN_ANTFISH_TASK",
            "CAT_OCEAN_OTHER"};

    private void write(String relative, String content) throws Exception {
        File file = new File(tmp.getRoot(), relative);
        file.getParentFile().mkdirs();
        Files.write(file.toPath(), content.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    public void emptyBaselineFailsAllChecks() {
        List<OceanRequestAudit.Check> checks =
                OceanRequestAudit.run(tmp.getRoot().getAbsolutePath());
        int passed = 0;
        for (OceanRequestAudit.Check check : checks) {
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
        budget.append("    public static final String CAT_OCEAN_HOME = \"ocean.home\";\n");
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

        write(S + "OceanBudget.java", ""
                + "public final class OceanBudget {\n"
                + "    private static final String BUDGET_FILE = \"antocean_daily_budget.json\";\n"
                + "    final File dir = key.isEmpty() ? null : FileUtil.getUserConfigDirectoryFile(key);\n"
                + "    budget = new MemberActionBudget(new MemberActionBudget.Store() {});\n"
                + "    public static boolean consume(String category) {\n"
                + "        String flag = OceanClock.dayScoped(\"antocean::budget::\" + category, now);\n"
                + "    }\n"
                + "    public static void roll() {}\n"
                + "}\n");

        write(S + "OceanRequestGate.java", ""
                + "public final class OceanRequestGate {\n"
                + "    private static final int MAX_ROUND_REQUESTS = 360;\n"
                + "    private static final long MIN_INTERVAL_MS = 350L;\n"
                + "    private static final long JITTER_MS = 250L;\n"
                + "    private static final int MAX_CONSECUTIVE_FAILURES = 3;\n"
                + "    private static final int DEFAULT_MAX_ATTEMPTS_PER_KEY = 6;\n"
                + "    private static final MemberRequestGate GATE = new MemberRequestGate(\"antOcean\",\n"
                + "            new MemberActionPacer(MAX_ROUND_REQUESTS, MIN_INTERVAL_MS, JITTER_MS, MAX_CONSECUTIVE_FAILURES),\n"
                + "            new MemberLoopGuard(MAX_ROUND_REQUESTS, 20, DEFAULT_MAX_ATTEMPTS_PER_KEY,\n"
                + "                    MAX_CONSECUTIVE_FAILURES, 3),\n"
                + "            OceanBudget::consume);\n"
                + "    public static void beginRound() {\n"
                + "        GATE.beginRound();\n"
                + "        OceanBudget.roll();\n"
                + "    }\n"
                + "    public static boolean allow(String key, String category) {\n"
                + "        return !GATE.isStopped()\n"
                + "                && GATE.tryRequest(key, maxAttemptsFor(category))\n"
                + "                && (GATE.isCore(key, category) || GATE.consumeBudget(category));\n"
                + "    }\n"
                + "    static int maxAttemptsFor(String category) {\n"
                + "        if (MemberActionBudget.CAT_OCEAN_TASK.equals(category)\n"
                + "                || MemberActionBudget.CAT_OCEAN_REPLICA.equals(category)\n"
                + "                || MemberActionBudget.CAT_OCEAN_ANTFISH_TASK.equals(category)) {\n"
                + "            return 24;\n"
                + "        }\n"
                + "        if (MemberActionBudget.CAT_OCEAN_FRIEND.equals(category)) {\n"
                + "            return 30;\n"
                + "        }\n"
                + "        if (MemberActionBudget.CAT_OCEAN_PROP.equals(category)) {\n"
                + "            return 60;\n"
                + "        }\n"
                + "        if (MemberActionBudget.CAT_OCEAN_ANTFISH.equals(category)) {\n"
                + "            return 220;\n"
                + "        }\n"
                + "        return DEFAULT_MAX_ATTEMPTS_PER_KEY;\n"
                + "    }\n"
                + "    public static void record(String raw) {\n"
                + "        GATE.record(toMemberOutcome(OceanResultPolicy.classify(new JSONObject(raw))));\n"
                + "    }\n"
                + "    static MemberResultPolicy.Outcome toMemberOutcome(OceanResultPolicy.Outcome outcome) {\n"
                + "        switch (outcome) {\n"
                + "            case ALREADY_DONE:\n"
                + "                return MemberResultPolicy.Outcome.ALREADY_DONE;\n"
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

        write(S + "AntOceanRpcCall.java", ""
                + "public class AntOceanRpcCall {\n"
                + "    private static String call(String api, String args, String detail) {\n"
                + "        String category = categoryOf(api, args);\n"
                + "        if (!OceanRequestGate.allow(requestKey(api, detail), category)) {\n"
                + "            return null;\n"
                + "        }\n"
                + "        String raw;\n"
                + "        try {\n"
                + "            raw = ApplicationHook.requestString(api, args);\n"
                + "        } catch (Throwable t) {\n"
                + "            OceanRequestGate.recordFailure();\n"
                + "            OceanRequestGate.sleep();\n"
                + "            return null;\n"
                + "        }\n"
                + "        OceanRequestGate.record(raw);\n"
                + "        OceanRequestGate.sleep();\n"
                + "        return raw;\n"
                + "    }\n"
                + "    static String categoryOf(String api, String args) {\n"
                + "        if (api.equals(\"alipay.antocean.ocean.h5.queryOceanStatus\")) { return 1; }\n"
                + "        if (api.equals(\"alipay.antocean.ocean.h5.queryUserRanking\")) { return 1; }\n"
                + "        if (api.equals(\"alipay.antocean.ocean.h5.cleanFriendOcean\")) { return 1; }\n"
                + "        if (api.equals(\"alipay.antocean.ocean.h5.queryTaskList\")) { return 1; }\n"
                + "        if (api.equals(\"alipay.antocean.ocean.h5.queryReplicaHome\")) { return 1; }\n"
                + "        if (api.equals(\"alipay.antocean.ocean.h5.collectReplicaAsset\")) { return 1; }\n"
                + "        if (api.equals(\"alipay.antocean.ocean.h5.unLockReplicaPhase\")) { return 1; }\n"
                + "        if (api.equals(\"alipay.antocean.ocean.h5.queryFishList\")) { return 1; }\n"
                + "        if (api.equals(\"alipay.antocean.ocean.h5.usePropByType\")) { return 1; }\n"
                + "        if (api.equals(\"alipay.antocean.ocean.h5.exchangeProp\")) { return 1; }\n"
                + "        if (api.equals(\"com.alipay.reading.game.dada.openDailyAnswer.getQuestion\")) { return 1; }\n"
                + "        if (api.equals(\"com.alipay.reading.game.dada.openDailyAnswer.submitAnswer\")) { return 1; }\n"
                + "        if (api.equals(\"alipay.antaifish.h5.touchfish\")) { return 1; }\n"
                + "        if (api.equals(\"alipay.antaifish.h5.fishAppraise\")) { return 1; }\n"
                + "        if (api.equals(\"com.alipay.antieptask.listTaskopengreen\")) { return 1; }\n"
                + "        if (api.equals(\"com.alipay.antieptask.receiveTaskAwardopengreen\")) { return 1; }\n"
                + "        if (args.contains(\"ANTAIFISH\")) { return 1; }\n"
                + "        if (args.contains(\"ANTOCEAN_AVATAR_TASK\")) { return 1; }\n"
                + "        return 1;\n"
                + "    }\n"
                + "    static String requestKey(String api, String detail) { return api; }\n"
                + "}\n");

        StringBuilder main = new StringBuilder("public class AntOcean {\n");
        main.append("    @Override\n    public void run() {\n        try {\n");
        main.append("            OceanRequestGate.beginRound();\n");
        main.append("            if (!queryOceanStatus() || OceanRequestGate.isStopped()) {\n                return;\n            }\n");
        for (int i = 0; i < 16; i++) {
            main.append("            if (OceanRequestGate.isStopped()) {\n                return;\n            }\n");
        }
        main.append("            OceanRequestGate.pause(1000);\n");
        main.append("        } catch (Throwable t) {}\n    }\n");
        main.append("    public void antfishRun() {\n");
        main.append("        if (!antfishQueryStatus() || OceanRequestGate.isStopped()) {\n            return;\n        }\n");
        main.append("    }\n");
        main.append("    private static JSONObject parse(String raw) {\n");
        main.append("        if (raw == null || raw.trim().isEmpty()) {\n            return null;\n        }\n");
        main.append("        return new JSONObject(raw);\n    }\n");
        main.append("    private static boolean receiveTaskAward(String a, String b, String c) {\n");
        main.append("        JSONObject jo = parse(AntOceanRpcCall.receiveTaskAward(a, b));\n");
        main.append("        if (jo == null) {\n                return false;\n            }\n");
        main.append("            if (MessageUtil.checkSuccess(TAG, jo)) {\n                return true;\n            }\n");
        main.append("        return false;\n    }\n");
        main.append("    private static Outcome attemptFinish(String a, String b) {\n");
        main.append("        JSONObject jo = parse(AntOceanRpcCall.finishTask(a, b));\n");
        main.append("        if (jo == null) {\n                return Outcome.RETRY;\n            }\n");
        main.append("        return Outcome.UNABLE;\n    }\n");
        main.append("    private static void cleanOcean() {\n");
        main.append("        JSONObject jo = parse(AntOceanRpcCall.cleanOcean(\"u\"));\n");
        main.append("        if (jo == null) {\n                    break;\n                }\n");
        main.append("    }\n");
        main.append("    private static void loops() {\n");
        main.append("        for (int i = 0; i < bubbleVOList.length(); i++) {\n");
        main.append("                if (OceanRequestGate.isStopped()) {\n                    return;\n                }\n        }\n");
        main.append("        for (int i = 0; i < rubbishNumber; i++) {\n");
        main.append("                if (OceanRequestGate.isStopped()) {\n                    break;\n                }\n        }\n");
        main.append("        for (int i = 0; i < canCollectAssetNum; i++) {\n");
        main.append("                if (OceanRequestGate.isStopped()) {\n                    break;\n                }\n        }\n");
        main.append("        while (pos < allRankingList.length()) {\n");
        main.append("                if (OceanRequestGate.isStopped()) {\n                    return;\n                }\n        }\n");
        main.append("        for (int cnt = 0; cnt < remain; cnt++) {\n");
        main.append("                if (OceanRequestGate.isStopped()) {\n                    break;\n                }\n        }\n");
        main.append("        while (duplicatePieceNum >= 10) {\n");
        main.append("                if (OceanRequestGate.isStopped()) {\n                    return;\n                }\n        }\n");
        main.append("        while (holdsNum > 0 && hasMore && pageNum < 50 && !PROP_NOT_ENOUGH.get()) {\n");
        main.append("                    if (OceanRequestGate.isStopped()) {\n                        return;\n                    }\n        }\n");
        main.append("        while (count < MAX_APPRAISE) {\n");
        main.append("                if (OceanRequestGate.isStopped()) {\n                    break;\n                }\n        }\n");
        main.append("        for (int i = 0; i < taskInfoList.length(); i++) {\n");
        main.append("                if (OceanRequestGate.isStopped()) {\n                    return;\n                }\n        }\n");
        main.append("        while (remainTouchChance > 0 && touchGuard < MAX_TOUCH) {\n");
        main.append("                if (OceanRequestGate.isStopped()) {\n                    break;\n                }\n        }\n");
        main.append("    }\n}\n");
        write(S + "AntOcean.java", main.toString());

        write(T + "MemberActionBudgetTest.java",
                "class MemberActionBudgetTest {\n"
                        + "    void t() {\n"
                        + "        assertEquals(243, m.size());\n"
                        + "        MemberActionBudget.CAT_OCEAN_HOME.getClass();\n"
                        + "        MemberActionBudget.CAT_OCEAN_FRIEND.getClass();\n"
                        + "        MemberActionBudget.CAT_OCEAN_TASK.getClass();\n"
                        + "        MemberActionBudget.CAT_OCEAN_REPLICA.getClass();\n"
                        + "        MemberActionBudget.CAT_OCEAN_PROP.getClass();\n"
                        + "        MemberActionBudget.CAT_OCEAN_ANSWER.getClass();\n"
                        + "        MemberActionBudget.CAT_OCEAN_ANTFISH.getClass();\n"
                        + "        MemberActionBudget.CAT_OCEAN_ANTFISH_TASK.getClass();\n"
                        + "        MemberActionBudget.CAT_OCEAN_OTHER.getClass();\n"
                        + "    }\n}\n");

        write(AT + "OceanRequestAuditTest.java", "class OceanRequestAuditTest {}\n");

        List<OceanRequestAudit.Check> checks =
                OceanRequestAudit.run(tmp.getRoot().getAbsolutePath());
        int passed = 0;
        StringBuilder failed = new StringBuilder();
        for (OceanRequestAudit.Check check : checks) {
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
