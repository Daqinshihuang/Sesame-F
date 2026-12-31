package io.github.daqinshihuang.sesame.model.task.antMember;

import static org.junit.Assert.assertEquals;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class MemberRequestAuditTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static final String J = "app/src/main/java/io/github/daqinshihuang/sesame/model/task/antMember/";

    private void write(String relative, String content) throws Exception {
        File file = new File(tmp.getRoot(), relative);
        file.getParentFile().mkdirs();
        Files.write(file.toPath(), content.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    public void emptyBaselineFailsAllChecks() {
        List<MemberRequestAudit.Check> checks = MemberRequestAudit.run(tmp.getRoot().getAbsolutePath());
        int passed = 0;
        for (MemberRequestAudit.Check check : checks) {
            if (check.pass) passed++;
        }
        assertEquals(0, passed);
        assertEquals(12, checks.size());
    }

    @Test
    public void patchedTreePassesAllChecks() throws Exception {
        write(J + "MemberActionBudget.java",
                "public final class MemberActionBudget {\n"
                        + "    public interface Store { String read(); void write(String c); }\n"
                        + "    public synchronized void roll(long nowMillis) { String t = MemberClock.todayKey(nowMillis); }\n"
                        + "    public synchronized boolean tryConsume(String c, long n) { return true; }\n"
                        + "    public String summary(long n) { jo.put(\"counts\", c); return \"\"; }\n"
                        + "    Map<String,Integer> defaultLimits() {\n"
                        + "        m.put(CAT_MEMBER_SIGN, 3); m.put(CAT_CERT_PAGE, 30); m.put(CAT_CERT_RECEIVE, 40);\n"
                        + "        m.put(CAT_TASK_FETCH, 20); m.put(CAT_TASK_QUERY, 20); m.put(CAT_TASK_APPLY, 60);\n"
                        + "        m.put(CAT_AD_TASK, 20); m.put(CAT_GOLD_SIGN, 1); m.put(CAT_GOLD_COLLECT, 3);\n"
                        + "        m.put(CAT_GOLD_CONSUME, 5); m.put(CAT_GOLD_TASK, 20); m.put(CAT_SESAME_TASK, 20);\n"
                        + "        m.put(CAT_SESAME_CLAIM, 20); m.put(CAT_SESAME_SIGN, 1); m.put(CAT_EXPRESS_TASK, 12);\n"
                        + "        m.put(CAT_GAME_PRIZE, 1); return m;\n"
                        + "    }\n"
                        + "}\n");

        write(J + "MemberActionPacer.java",
                "public final class MemberActionPacer {\n"
                        + "    private final long jitterMs = 350L;\n"
                        + "    long mix(int x) { return x; }\n"
                        + "    StopReason stopReason() { return StopReason.RISK_CONTROL == null ? StopReason.CONSECUTIVE_FAILURES : null; }\n"
                        + "}\n");

        write(J + "MemberLoopGuard.java",
                "public final class MemberLoopGuard {\n"
                        + "    public synchronized boolean claim(String scope, String id) { return true; }\n"
                        + "    StopReason stopReason() { return StopReason.NO_PROGRESS == null ? StopReason.KEY_ATTEMPTS : null; }\n"
                        + "}\n");

        write(J + "BaseAntMember.java",
                "public abstract class BaseAntMember {\n"
                        + "    private static final String BUDGET_FILE = \"member_daily_budget.json\";\n"
                        + "    protected static final MemberActionPacer PACER = new MemberActionPacer();\n"
                        + "    protected static final MemberLoopGuard GUARD = new MemberLoopGuard();\n"
                        + "    protected static MemberActionBudget budget() {\n"
                        + "        final File dir = FileUtil.getUserConfigDirectoryFile(key);\n"
                        + "        memberBudget = new MemberActionBudget(store, key, System.currentTimeMillis());\n"
                        + "        return memberBudget;\n"
                        + "    }\n"
                        + "    protected static void beginMemberRound() {\n"
                        + "        PACER.reset();\n"
                        + "        GUARD.beginRound();\n"
                        + "        budget().roll(System.currentTimeMillis());\n"
                        + "    }\n"
                        + "    protected static void paceSleep() {\n"
                        + "        long wait = PACER.delayBeforeNext(System.currentTimeMillis());\n"
                        + "    }\n"
                        + "    void fetch() {\n"
                        + "        consumeBudget(MemberActionBudget.CAT_TASK_FETCH);\n"
                        + "        consumeBudget(MemberActionBudget.CAT_TASK_QUERY);\n"
                        + "        recordOutcome(outcomeOf(jo));\n"
                        + "        recordOutcome(outcomeOf(jo));\n"
                        + "    }\n"
                        + "    void browse() {\n"
                        + "        String scope = it.adTask ? \"adRoute\" : \"memberBrowse\";\n"
                        + "        if (!GUARD.claim(scope, name + \":\" + id)) {}\n"
                        + "        if (!GUARD.tryRequest()) {}\n"
                        + "        consumeApplyBudget(it);\n"
                        + "        consumeBudget(MemberActionBudget.CAT_TASK_APPLY);\n"
                        + "        recordOutcome(execOutcome);\n"
                        + "    }\n"
                        + "    void ad() {\n"
                        + "        consumeBudget(MemberActionBudget.CAT_AD_TASK);\n"
                        + "        GUARD.claim(\"adTask\", bizId);\n"
                        + "        recordOutcome(outcomeOf(applyJo));\n"
                        + "        recordOutcome(outcomeOf(finishJo));\n"
                        + "    }\n"
                        + "}\n");

        write(J + "AntMember.java",
                "public class AntMember extends BaseAntMember {\n"
                        + "    public void run() { beginMemberRound(); }\n"
                        + "    void checkOutcome() { if (MemberResultPolicy.shouldStopLoop(recOutcome)) {} }\n"
                        + "    void sign() {\n"
                        + "        consumeBudget(MemberActionBudget.CAT_MEMBER_SIGN);\n"
                        + "        consumeBudget(MemberActionBudget.CAT_CERT_PAGE);\n"
                        + "        if (!consumeBudget(MemberActionBudget.CAT_CERT_RECEIVE))\n"
                        + "                        return false;\n"
                        + "        paceSleep();\n"
                        + "        AntMemberRpcCall.receivePointByUser(id);\n"
                        + "    }\n"
                        + "    void gold() {\n"
                        + "        consumeBudget(MemberActionBudget.CAT_GOLD_SIGN);\n"
                        + "        consumeBudget(MemberActionBudget.CAT_GOLD_COLLECT);\n"
                        + "        consumeBudget(MemberActionBudget.CAT_GOLD_CONSUME);\n"
                        + "        consumeBudget(MemberActionBudget.CAT_GOLD_TASK);\n"
                        + "        if (!GUARD.tryRequest(\"goldTask\", taskId)) {}\n"
                        + "    }\n"
                        + "    void sesame() {\n"
                        + "        consumeBudget(MemberActionBudget.CAT_SESAME_TASK);\n"
                        + "        consumeBudget(MemberActionBudget.CAT_SESAME_CLAIM);\n"
                        + "        consumeBudget(MemberActionBudget.CAT_SESAME_SIGN);\n"
                        + "        consumeBudget(MemberActionBudget.CAT_EXPRESS_TASK);\n"
                        + "        consumeBudget(MemberActionBudget.CAT_GAME_PRIZE);\n"
                        + "        GUARD.claim(\"sesameTask\", taskTemplateId);\n"
                        + "        GUARD.claim(\"expressRecommend\", taskId);\n"
                        + "        GUARD.claim(\"expressOrdinary\", taskId);\n"
                        + "    }\n"
                        + "    /* void old() { TimeUtil.sleep(500); } */\n"
                        + "}\n");

        List<MemberRequestAudit.Check> checks = MemberRequestAudit.run(tmp.getRoot().getAbsolutePath());
        int passed = 0;
        StringBuilder failed = new StringBuilder();
        for (MemberRequestAudit.Check check : checks) {
            if (check.pass) {
                passed++;
            } else {
                failed.append("\n").append(check.name).append(" :: ").append(check.detail);
            }
        }
        assertEquals("failed:" + failed, 12, passed);
    }

    @Test
    public void commentSleepDoesNotAffectPacingCheck() throws Exception {
        assertEquals("\nx = 1;",
                MemberRequestAudit.stripComments("// TimeUtil.sleep(500);\nx = 1;"));
        assertEquals("x = 1; ", MemberRequestAudit.stripComments("x = 1; /* TimeUtil.sleep(300); */"));
    }
}
