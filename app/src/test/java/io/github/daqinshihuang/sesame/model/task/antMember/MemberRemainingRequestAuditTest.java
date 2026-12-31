package io.github.daqinshihuang.sesame.model.task.antMember;

import static org.junit.Assert.assertEquals;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class MemberRemainingRequestAuditTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static final String J = "app/src/main/java/io/github/daqinshihuang/sesame/model/task/antMember/";
    private static final String T = "app/src/test/java/io/github/daqinshihuang/sesame/model/task/antMember/";

    private void write(String relative, String content) throws Exception {
        File file = new File(tmp.getRoot(), relative);
        file.getParentFile().mkdirs();
        Files.write(file.toPath(), content.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    public void emptyBaselineFailsAllChecks() {
        List<MemberRemainingRequestAudit.Check> checks =
                MemberRemainingRequestAudit.run(tmp.getRoot().getAbsolutePath());
        int passed = 0;
        for (MemberRemainingRequestAudit.Check check : checks) {
            if (check.pass) {
                passed++;
            }
        }
        assertEquals(0, passed);
        assertEquals(12, checks.size());
    }

    @Test
    public void patchedTreePassesAllChecks() throws Exception {
        write(J + "MemberRequestGate.java",
                "public final class MemberRequestGate {\n"
                        + "    public interface BudgetGate { boolean consume(String category); }\n"
                        + "    private final String scope = \"s\";\n"
                        + "    private final MemberActionPacer pacer = null;\n"
                        + "    private final MemberLoopGuard guard = null;\n"
                        + "    public synchronized void beginRound() {}\n"
                        + "    public void beginDayIfNeeded() {}\n"
                        + "    public synchronized void beginDayIfNeeded(long nowMillis) {}\n"
                        + "    public synchronized boolean consumeBudget(String category) { return true; }\n"
                        + "    public boolean record(JSONObject jo) { return record(MemberResultPolicy.classify(jo)); }\n"
                        + "    public void sleep() { long wait = 1L; TimeUtil.sleep(wait); }\n"
                        + "}\n");

        StringBuilder budget = new StringBuilder("public final class MemberActionBudget {\n");
        String[] cats = {"CAT_ALCHEMY_SIGN", "CAT_ALCHEMY_QUERY", "CAT_ALCHEMY_ACTION", "CAT_POINT_BOX",
                "CAT_BEAN_INDEX", "CAT_BEAN_SIGN", "CAT_BEAN_TASK", "CAT_BEAN_EXCHANGE",
                "CAT_GAME_SIGN", "CAT_GAME_POINT_BALL", "CAT_GAME_P2E_POLL", "CAT_GAME_P2E_ACT",
                "CAT_GAME_P2E_SIGN", "CAT_GAME_P2E_DRAW", "CAT_GAME_CASH", "CAT_GAME_MINIGAME",
                "CAT_GAME_EXPOSED"};
        for (String c : cats) {
            budget.append("    public static final String ").append(c).append(" = \"").append(c).append("\";\n");
        }
        budget.append("    Map<String, Integer> defaultLimits() { Map<String, Integer> m = new LinkedHashMap<>();\n");
        for (String c : cats) {
            budget.append("        m.put(").append(c).append(", 1);\n");
        }
        budget.append("        return m; }\n");
        budget.append("    public static String label(String category) { String cat = norm(category);\n");
        for (String c : cats) {
            budget.append("        if (").append(c).append(".equals(cat)) { return \"x\"; }\n");
        }
        budget.append("        return cat; }\n}\n");
        write(J + "MemberActionBudget.java", budget.toString());

        write(J + "SesameAlchemy.java",
                "public class SesameAlchemy {\n"
                        + "    private static final MemberRequestGate GATE = new MemberRequestGate(\"alchemy\",\n"
                        + "            new MemberActionPacer(120, 500L, 350L, 3), new MemberLoopGuard(120, 12, 3, 3, 3),\n"
                        + "            BaseAntMember::consumeBudget);\n"
                        + "    void run() {\n"
                        + "        GATE.beginRound();\n"
                        + "        GATE.consumeBudget(MemberActionBudget.CAT_ALCHEMY_SIGN);\n"
                        + "        GATE.consumeBudget(MemberActionBudget.CAT_ALCHEMY_QUERY);\n"
                        + "        GATE.consumeBudget(MemberActionBudget.CAT_ALCHEMY_ACTION);\n"
                        + "        GATE.consumeBudget(MemberActionBudget.CAT_POINT_BOX);\n"
                        + "        GATE.consumeBudget(MemberActionBudget.CAT_BEAN_INDEX);\n"
                        + "        GATE.consumeBudget(MemberActionBudget.CAT_BEAN_SIGN);\n"
                        + "        GATE.consumeBudget(MemberActionBudget.CAT_BEAN_TASK);\n"
                        + "        GATE.consumeBudget(MemberActionBudget.CAT_BEAN_EXCHANGE);\n"
                        + "        GATE.record(jo);\n"
                        + "        if (GATE.isStopped()) { return; }\n"
                        + "        GATE.sleep();\n"
                        + "    }\n"
                        + "    void loop() {\n"
                        + "        while (remaining > 0 && guard-- > 0) {\n"
                        + "                if (GATE.isStopped() || !GATE.tryRequest() || !GATE.consumeBudget(c)) {\n"
                        + "                    break;\n"
                        + "                }\n"
                        + "        }\n"
                        + "        GATE.claim(\"useItem\", itemId);\n"
                        + "        GATE.claim(\"stageAward\");\n"
                        + "        GATE.tryRequest(\"zhimaPoll:\" + taskType, 3);\n"
                        + "    }\n"
                        + "    void tasks() {\n"
                        + "        GATE.claim(\"beanTask\", taskType);\n"
                        + "        GATE.claim(\"beanFinish\", taskType + \":\" + cnt);\n"
                        + "        pollAndReceiveZhimaGame(sceneCode, taskType, title);\n"
                        + "        GATE.record(jo);\n"
                        + "            if (GATE.isStopped()) {\n"
                        + "                return;\n"
                        + "            }\n"
                        + "        TimeUtil.sleep(2000);\n"
                        + "    }\n"
                        + "}\n");

        write(J + "GameCenter.java",
                "public class GameCenter {\n"
                        + "    private static final MemberRequestGate GATE = new MemberRequestGate(\"gameCenter\",\n"
                        + "            new MemberActionPacer(240, 600L, 350L, 3), new MemberLoopGuard(240, 24, 3, 3, 3),\n"
                        + "            BaseAntMember::consumeBudget);\n"
                        + "    void run() {\n"
                        + "        GATE.beginRound();\n"
                        + "        MemberActionBudget.CAT_GAME_SIGN.getClass();\n"
                        + "        MemberActionBudget.CAT_GAME_POINT_BALL.getClass();\n"
                        + "        MemberActionBudget.CAT_GAME_P2E_POLL.getClass();\n"
                        + "        MemberActionBudget.CAT_GAME_P2E_ACT.getClass();\n"
                        + "        MemberActionBudget.CAT_GAME_P2E_SIGN.getClass();\n"
                        + "        MemberActionBudget.CAT_GAME_P2E_DRAW.getClass();\n"
                        + "        MemberActionBudget.CAT_GAME_CASH.getClass();\n"
                        + "        MemberActionBudget.CAT_GAME_EXPOSED.getClass();\n"
                        + "        call(MemberActionBudget.CAT_GAME_P2E_POLL, GameCenterRpcCall::queryP2eHomePage);\n"
                        + "        GATE.sleep();\n"
                        + "        TimeUtil.sleep(500 + (long) (Math.random() * 1500));\n"
                        + "        TimeUtil.sleep(2500);\n"
                        + "    }\n"
                        + "    private static JSONObject call(String category, java.util.function.Supplier<String> rpc) {\n"
                        + "        if (GATE.isStopped() || !GATE.tryRequest() || !GATE.consumeBudget(category)) {\n"
                        + "            return null;\n"
                        + "        }\n"
                        + "        String text = rpc.get();\n"
                        + "        JSONObject jo = json(text);\n"
                        + "        GATE.record(jo);\n"
                        + "        MemberResultPolicy.Outcome.RETRYABLE.getClass();\n"
                        + "        return jo;\n"
                        + "    }\n"
                        + "    private static JSONObject callSoft(String category, java.util.function.Supplier<String> rpc) {\n"
                        + "        if (GATE.isStopped() || !GATE.consumeBudget(category)) {\n"
                        + "            return null;\n"
                        + "        }\n"
                        + "        JSONObject jo = json(rpc.get());\n"
                        + "        return jo;\n"
                        + "    }\n"
                        + "    void p2e() {\n"
                        + "        for (int round = 1; round <= 24; round++) {\n"
                        + "            if (GATE.isStopped() || !GATE.tryNextRound()) { break; }\n"
                        + "            if (!GATE.claim(\"p2eReceive\", taskId)) { continue; }\n"
                        + "            if (!GATE.claim(\"p2eSignup\", taskId)) { continue; }\n"
                        + "            if (!GATE.tryRequest(\"p2eSend:\" + taskId, 2)) { continue; }\n"
                        + "            if (!GATE.tryRequest(\"p2eVendor:\" + taskId)) { continue; }\n"
                        + "            if (!GATE.tryRequest(\"p2eFloat:\" + taskId, 2)) { continue; }\n"
                        + "            if (ack == null || ack.has(\"errorCode\")) { break; }\n"
                        + "        }\n"
                        + "    }\n"
                        + "}\n");

        write(J + "GameCenterMiniGameReporter.java",
                "public class GameCenterMiniGameReporter {\n"
                        + "    private static final MemberRequestGate GATE = new MemberRequestGate(\"miniGame\",\n"
                        + "            new MemberActionPacer(80, 1000L, 350L, 3), new MemberLoopGuard(80, 12, 3, 3, 3),\n"
                        + "            BaseAntMember::consumeBudget);\n"
                        + "    public static int report(Spec spec, int times) {\n"
                        + "        GATE.beginDayIfNeeded();\n"
                        + "        if (GATE.isStopped() || !GATE.tryRequest(\"report:\" + spec.appId, 6)\n"
                        + "                || !GATE.consumeBudget(MemberActionBudget.CAT_GAME_MINIGAME)) {\n"
                        + "            return 0;\n"
                        + "        }\n"
                        + "        GATE.record(done > 0 ? MemberResultPolicy.Outcome.SUCCESS\n"
                        + "                : MemberResultPolicy.Outcome.RETRYABLE);\n"
                        + "        return 0;\n"
                        + "    }\n"
                        + "    private static String http() {\n"
                        + "        if (GATE.isStopped()) {\n"
                        + "            // 闸门熔断/预算耗尽：不再发起新的厂商请求，调用方按失败收尾\n"
                        + "            return null;\n"
                        + "        }\n"
                        + "        GATE.sleep();\n"
                        + "        return null;\n"
                        + "    }\n"
                        + "}\n");

        write(T + "MemberRequestGateTest.java", "public class MemberRequestGateTest {}\n");
        write(T + "MemberRemainingRequestAuditTest.java", "public class MemberRemainingRequestAuditTest {}\n");

        List<MemberRemainingRequestAudit.Check> checks =
                MemberRemainingRequestAudit.run(tmp.getRoot().getAbsolutePath());
        int passed = 0;
        StringBuilder failed = new StringBuilder();
        for (MemberRemainingRequestAudit.Check check : checks) {
            if (check.pass) {
                passed++;
            } else {
                failed.append("\n").append(check.name).append(" :: ").append(check.detail);
            }
        }
        assertEquals("failed:" + failed, 12, passed);
    }

    @Test
    public void commentSleepDoesNotAffectPacingCheck() {
        assertEquals("\nx = 1;",
                MemberRemainingRequestAudit.stripComments("// TimeUtil.sleep(500);\nx = 1;"));
        assertEquals("x = 1; ", MemberRemainingRequestAudit.stripComments("x = 1; /* TimeUtil.sleep(1200); */"));
    }
}
