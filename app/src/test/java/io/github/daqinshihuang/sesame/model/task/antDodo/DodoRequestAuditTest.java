package io.github.daqinshihuang.sesame.model.task.antDodo;

import static org.junit.Assert.assertEquals;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class DodoRequestAuditTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static final String S = "app/src/main/java/io/github/daqinshihuang/sesame/model/task/antDodo/";
    private static final String AM = "app/src/main/java/io/github/daqinshihuang/sesame/model/task/antMember/";
    private static final String T = "app/src/test/java/io/github/daqinshihuang/sesame/model/task/antMember/";
    private static final String AT = "app/src/test/java/io/github/daqinshihuang/sesame/model/task/antDodo/";

    private static final String[] NEW_CATS = {
            "CAT_DODO_HOME", "CAT_DODO_TASK", "CAT_DODO_COLLECT", "CAT_DODO_PROP", "CAT_DODO_BOOK",
            "CAT_DODO_GIFT", "CAT_DODO_FRIEND", "CAT_DODO_CARD", "CAT_DODO_OTHER"};

    private void write(String relative, String content) throws Exception {
        File file = new File(tmp.getRoot(), relative);
        file.getParentFile().mkdirs();
        Files.write(file.toPath(), content.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    public void emptyBaselineFailsAllChecks() {
        List<DodoRequestAudit.Check> checks =
                DodoRequestAudit.run(tmp.getRoot().getAbsolutePath());
        int passed = 0;
        for (DodoRequestAudit.Check check : checks) {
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
        budget.append("    public static final String CAT_DODO_HOME = \"dodo.home\";\n");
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

        write(S + "DodoBudget.java", ""
                + "public final class DodoBudget {\n"
                + "    private static final String BUDGET_FILE = \"antdodo_daily_budget.json\";\n"
                + "    final File dir = key.isEmpty() ? null : FileUtil.getUserConfigDirectoryFile(key);\n"
                + "    budget = new MemberActionBudget(new MemberActionBudget.Store() {});\n"
                + "    public static boolean consume(String category) {\n"
                + "        String flag = DodoClock.dayScoped(\"antdodo::budget::\" + category, now);\n"
                + "    }\n"
                + "    public static void roll() {}\n"
                + "}\n");

        write(S + "DodoRequestGate.java", ""
                + "public final class DodoRequestGate {\n"
                + "    private static final int MAX_ROUND_REQUESTS = 300;\n"
                + "    private static final long MIN_INTERVAL_MS = 350L;\n"
                + "    private static final long JITTER_MS = 250L;\n"
                + "    private static final int MAX_CONSECUTIVE_FAILURES = 3;\n"
                + "    private static final int DEFAULT_MAX_ATTEMPTS_PER_KEY = 6;\n"
                + "    private static final MemberRequestGate GATE = new MemberRequestGate(\"antDodo\",\n"
                + "            new MemberActionPacer(MAX_ROUND_REQUESTS, MIN_INTERVAL_MS, JITTER_MS, MAX_CONSECUTIVE_FAILURES),\n"
                + "            new MemberLoopGuard(MAX_ROUND_REQUESTS, 20, DEFAULT_MAX_ATTEMPTS_PER_KEY,\n"
                + "                    MAX_CONSECUTIVE_FAILURES, 3),\n"
                + "            DodoBudget::consume);\n"
                + "    public static void beginRound() {\n"
                + "        GATE.beginRound();\n"
                + "        DodoBudget.roll();\n"
                + "    }\n"
                + "    public static boolean allow(String key, String category) {\n"
                + "        return !GATE.isStopped()\n"
                + "                && GATE.tryRequest(key, maxAttemptsFor(category))\n"
                + "                && (GATE.isCore(key, category) || GATE.consumeBudget(category));\n"
                + "    }\n"
                + "    static int maxAttemptsFor(String category) {\n"
                + "        if (MemberActionBudget.CAT_DODO_TASK.equals(category)) {\n"
                + "            return 40;\n"
                + "        }\n"
                + "        if (MemberActionBudget.CAT_DODO_BOOK.equals(category)) {\n"
                + "            return 40;\n"
                + "        }\n"
                + "        if (MemberActionBudget.CAT_DODO_PROP.equals(category)) {\n"
                + "            return 40;\n"
                + "        }\n"
                + "        if (MemberActionBudget.CAT_DODO_COLLECT.equals(category)) {\n"
                + "            return 24;\n"
                + "        }\n"
                + "        if (MemberActionBudget.CAT_DODO_GIFT.equals(category)) {\n"
                + "            return 60;\n"
                + "        }\n"
                + "        if (MemberActionBudget.CAT_DODO_CARD.equals(category)) {\n"
                + "            return 12;\n"
                + "        }\n"
                + "        if (MemberActionBudget.CAT_DODO_HOME.equals(category)) {\n"
                + "            return 12;\n"
                + "        }\n"
                + "        if (MemberActionBudget.CAT_DODO_FRIEND.equals(category)) {\n"
                + "            return 4;\n"
                + "        }\n"
                + "        return DEFAULT_MAX_ATTEMPTS_PER_KEY;\n"
                + "    }\n"
                + "    public static void record(String raw) {\n"
                + "        GATE.record(toMemberOutcome(DodoResultPolicy.classify(new JSONObject(raw))));\n"
                + "    }\n"
                + "    static MemberResultPolicy.Outcome toMemberOutcome(DodoResultPolicy.Outcome outcome) {\n"
                + "        switch (outcome) {\n"
                + "            case ALREADY_DONE:\n"
                + "                return MemberResultPolicy.Outcome.ALREADY_DONE;\n"
                + "            case QUOTA_FULL:\n"
                + "                return MemberResultPolicy.Outcome.QUOTA_LIMIT;\n"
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

        write(S + "AntDodoRpcCall.java", ""
                + "public class AntDodoRpcCall {\n"
                + "    private static String call(String api, String args, String detail) {\n"
                + "        String category = categoryOf(api, args);\n"
                + "        if (!DodoRequestGate.allow(requestKey(api, detail), category)) {\n"
                + "            return null;\n"
                + "        }\n"
                + "        String raw;\n"
                + "        try {\n"
                + "            raw = ApplicationHook.requestString(api, args);\n"
                + "        } catch (Throwable t) {\n"
                + "            DodoRequestGate.recordFailure();\n"
                + "            DodoRequestGate.sleep();\n"
                + "            return null;\n"
                + "        }\n"
                + "        DodoRequestGate.record(raw);\n"
                + "        DodoRequestGate.sleep();\n"
                + "        return raw;\n"
                + "    }\n"
                + "    static String categoryOf(String api, String args) {\n"
                + "        if (api.equals(\"alipay.antdodo.rpc.h5.homePage\")) { return 1; }\n"
                + "        if (api.equals(\"alipay.antdodo.rpc.h5.queryAnimalStatus\")) { return 1; }\n"
                + "        if (api.equals(\"alipay.antdodo.rpc.h5.queryMyAchievement\")) { return 1; }\n"
                + "        if (api.equals(\"alipay.antdodo.rpc.h5.queryMedalAndConfig\")) { return 1; }\n"
                + "        if (api.equals(\"alipay.antdodo.rpc.h5.taskEntrance\")) { return 1; }\n"
                + "        if (api.equals(\"alipay.antdodo.rpc.h5.taskList\")) { return 1; }\n"
                + "        if (api.equals(\"com.alipay.antiep.finishTask\")) { return 1; }\n"
                + "        if (api.equals(\"com.alipay.antiep.receiveTaskAward\")) { return 1; }\n"
                + "        if (api.equals(\"alipay.antdodo.rpc.h5.collect\")) { return 1; }\n"
                + "        if (api.equals(\"alipay.antdodo.rpc.h5.propList\")) { return 1; }\n"
                + "        if (api.equals(\"alipay.antdodo.rpc.h5.consumeProp\")) { return 1; }\n"
                + "        if (api.equals(\"alipay.antdodo.rpc.h5.queryBookList\")) { return 1; }\n"
                + "        if (api.equals(\"alipay.antdodo.rpc.h5.queryBookInfo\")) { return 1; }\n"
                + "        if (api.equals(\"alipay.antdodo.rpc.h5.queryBookAnimalList\")) { return 1; }\n"
                + "        if (api.equals(\"alipay.antdodo.rpc.h5.generateBookMedal\")) { return 1; }\n"
                + "        if (api.equals(\"alipay.antdodo.rpc.h5.social\")) { return 1; }\n"
                + "        if (api.equals(\"alipay.antdodo.rpc.h5.queryFriend\")) { return 1; }\n"
                + "        if (api.equals(\"alipay.antdodo.rpc.h5.scratchCard\")) { return 1; }\n"
                + "        return 1;\n"
                + "    }\n"
                + "    static String requestKey(String api, String detail) { return api; }\n"
                + "}\n");

        StringBuilder main = new StringBuilder("public class AntDodo {\n");
        main.append("    @Override\n    public void run() {\n        try {\n");
        main.append("            DodoRequestGate.beginRound();\n");
        main.append("            if (!dodoInfo()) {\n");
        main.append("                if (DodoRequestGate.isStopped()) {\n");
        main.append("                    Log.record(\"神奇物种⏹️本轮请求已熔断提前结束：\" + DodoRequestGate.stopDetail());\n");
        main.append("                } else {\n");
        main.append("                    Log.record(\"神奇物种⚠️宿主会话不可用，本轮跳过\");\n");
        main.append("                }\n");
        main.append("                return;\n");
        main.append("            }\n");
        for (int i = 0; i < 30; i++) {
            main.append("            if (DodoRequestGate.isStopped()) {\n                return;\n            }\n");
        }
        main.append("            DodoRequestGate.pause(500L);\n");
        main.append("        } catch (Throwable t) {}\n    }\n");
        main.append("    private static JSONObject parse(String raw) {\n");
        main.append("        if (raw == null || raw.trim().isEmpty()) {\n            return null;\n        }\n");
        main.append("        return new JSONObject(raw);\n    }\n");
        main.append("    private static String queryBookListWithRetry(int pageSize, int pageStart) {\n");
        main.append("        String res = AntDodoRpcCall.queryBookList(pageSize, pageStart);\n");
        main.append("        JSONObject jo = parse(res);\n");
        main.append("            if (jo == null) {\n");
        main.append("                // 闸门拒绝 / 解析失败：不再重试\n");
        main.append("                break;\n");
        main.append("            }\n");
        main.append("        if (jo == null || !MessageUtil.checkResultCode(TAG, jo)) {\n");
        main.append("            return false;\n");
        main.append("        }\n");
        main.append("        return res;\n    }\n");
        main.append("    private static boolean receiveTaskAward(String a, String b, String c) {\n");
        main.append("        JSONObject jo = parse(AntDodoRpcCall.receiveTaskAward(a, b));\n");
        main.append("        if (jo == null) {\n                return false;\n            }\n");
        main.append("            if (MessageUtil.checkSuccess(TAG, jo)) {\n                return true;\n            }\n");
        main.append("        return false;\n    }\n");
        main.append("    private static Outcome attemptFinish(String a, String b) {\n");
        main.append("        JSONObject jo = parse(AntDodoRpcCall.finishTask(a, b));\n");
        main.append("        if (jo == null) {\n                return Outcome.RETRY;\n            }\n");
        main.append("        return Outcome.UNABLE;\n    }\n");
        main.append("    private static void collectAnimalCard() {\n");
        main.append("        JSONObject jo = home();\n");
        main.append("                    if (MessageUtil.checkResultCode(TAG, jo)) {\n");
        main.append("                        JSONObject x = jo.getJSONObject(\"data\");\n");
        main.append("                    }\n");
        main.append("                    for (int j = 0; j < leftFreeQuota; j++) {\n");
        main.append("                        if (DodoRequestGate.isStopped()) {\n                            break;\n                        }\n");
        main.append("                        jo = parse(AntDodoRpcCall.collect());\n");
        main.append("                        if (jo == null) {\n                            break;\n                        }\n");
        main.append("                        if (MessageUtil.checkResultCode(TAG, jo)) {\n                        }\n");
        main.append("                    }\n");
        main.append("    }\n");
        main.append("    private static void loops() {\n");
        main.append("        do {\n");
        main.append("                    if (DodoRequestGate.isStopped()) {\n                        break;\n                    }\n");
        main.append("                    JSONObject jo = parse(AntDodoRpcCall.queryBookAnimalList(18, pageStart));\n");
        main.append("        } while (hasMore);\n");
        main.append("        for (int i = 0; i < taskGroupInfoList.length(); i++) {\n");
        main.append("                if (DodoRequestGate.isStopped()) {\n                    return;\n                }\n        }\n");
        main.append("        for (int j = 0; j < taskInfoList.length(); j++) {\n");
        main.append("                    if (DodoRequestGate.isStopped()) {\n                        return;\n                    }\n        }\n");
        main.append("        do {\n");
        main.append("                if (DodoRequestGate.isStopped()) {\n                    break;\n                }\n");
        main.append("                if (!guard.beginRound() || !guard.tryRequest()) {\n                    break;\n                }\n");
        main.append("        } while (true);\n");
        main.append("        for (int i = 0; i < propList.length(); i++) {\n");
        main.append("                    if (DodoRequestGate.isStopped()) {\n                        break;\n                    }\n        }\n");
        main.append("        for (int i = 0; i < bookForUserList.length(); i++) {\n");
        main.append("                    if (DodoRequestGate.isStopped()) {\n                        break;\n                    }\n        }\n");
        main.append("        for (int i = 0; i < animalForUserList.length(); i++) {\n");
        main.append("                if (DodoRequestGate.isStopped()) {\n                    return animal;\n                }\n        }\n");
        main.append("        for (int i = 0; i < friendList.length() && count > 0; i++) {\n");
        main.append("                    if (DodoRequestGate.isStopped()) {\n                        return;\n                    }\n        }\n");
        main.append("        for (int i = 0; i < curCollection.length(); i++) {\n");
        main.append("                if (DodoRequestGate.isStopped()) {\n                    break;\n                }\n        }\n");
        main.append("        for (int i = 0; i < cardList.length(); i++) {\n");
        main.append("                if (DodoRequestGate.isStopped()) {\n                    break;\n                }\n        }\n");
        main.append("        for (int j = 0; j < count; j++) {\n");
        main.append("                    if (DodoRequestGate.isStopped()) {\n                        return;\n                    }\n        }\n");
        main.append("    }\n}\n");
        write(S + "AntDodo.java", main.toString());

        write(T + "MemberActionBudgetTest.java",
                "class MemberActionBudgetTest {\n"
                        + "    void t() {\n"
                        + "        assertEquals(243, m.size());\n"
                        + "        MemberActionBudget.CAT_DODO_HOME.getClass();\n"
                        + "        MemberActionBudget.CAT_DODO_TASK.getClass();\n"
                        + "        MemberActionBudget.CAT_DODO_COLLECT.getClass();\n"
                        + "        MemberActionBudget.CAT_DODO_PROP.getClass();\n"
                        + "        MemberActionBudget.CAT_DODO_BOOK.getClass();\n"
                        + "        MemberActionBudget.CAT_DODO_GIFT.getClass();\n"
                        + "        MemberActionBudget.CAT_DODO_FRIEND.getClass();\n"
                        + "        MemberActionBudget.CAT_DODO_CARD.getClass();\n"
                        + "        MemberActionBudget.CAT_DODO_OTHER.getClass();\n"
                        + "    }\n}\n");

        write(AT + "DodoRequestAuditTest.java", "class DodoRequestAuditTest {}\n");
        write(AT + "DodoRequestGateTest.java", "class DodoRequestGateTest {}\n");

        List<DodoRequestAudit.Check> checks =
                DodoRequestAudit.run(tmp.getRoot().getAbsolutePath());
        int passed = 0;
        StringBuilder failed = new StringBuilder();
        for (DodoRequestAudit.Check check : checks) {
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
