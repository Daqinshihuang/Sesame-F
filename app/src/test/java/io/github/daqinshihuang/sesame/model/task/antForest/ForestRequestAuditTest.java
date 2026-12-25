package io.github.daqinshihuang.sesame.model.task.antForest;

import static org.junit.Assert.assertEquals;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class ForestRequestAuditTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static final String F = "app/src/main/java/io/github/daqinshihuang/sesame/model/task/antForest/";
    private static final String AM = "app/src/main/java/io/github/daqinshihuang/sesame/model/task/antMember/";
    private static final String T = "app/src/test/java/io/github/daqinshihuang/sesame/model/task/antMember/";
    private static final String TF = "app/src/test/java/io/github/daqinshihuang/sesame/model/task/antForest/";

    private static final String[] FOREST_FILES = {
            "ForestBudget.java", "ForestRequestGate.java", "AntForestRpcCall.java",
            "ForestVitalitySecKill.java",
            "AntForestV2.java", "AntForestEnergy.java", "GreenLifeRpcCall.java",
            "EcoLifeRpcCall.java", "GreenPlantBrowse.java", "ReadForestRpcCall.java",
            "ReadForestTask.java", "FriendCleanup.java", "AntForestDress.java",
            "AntForestEcoLife.java", "AntForestEnergyLog.java", "AntForestGame.java",
            "AntForestGreenLife.java", "AntForestMall.java", "AntForestPatrol.java",
            "AntForestProp.java", "AntForestPvp.java", "AntForestTask.java",
            "AntForestTeam.java", "AntForestWater.java", "ForestChouChouLe.java",
            "MultiplierCardPlanner.java", "Privilege.java", "WhackMole.java"};

    private void copyFromRepo(String relative) throws Exception {
        // Gradle 跑单测时工作目录是模块目录（app/），不是仓库根：从当前目录逐级向上找，
        // 否则会静默找不到文件、合成出一棵空树，用例变成「无论代码怎样都失败」
        File src = null;
        File dir = new File("").getAbsoluteFile();
        while (dir != null) {
            File candidate = new File(dir, relative);
            if (candidate.isFile()) {
                src = candidate;
                break;
            }
            dir = dir.getParentFile();
        }
        if (src == null) {
            return;
        }
        File dst = new File(tmp.getRoot(), relative);
        dst.getParentFile().mkdirs();
        Files.copy(src.toPath(), dst.toPath());
    }

    private void write(String relative, String content) throws Exception {
        File file = new File(tmp.getRoot(), relative);
        file.getParentFile().mkdirs();
        Files.write(file.toPath(), content.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    public void emptyBaselineFailsAllChecks() {
        List<ForestRequestAudit.Check> checks = ForestRequestAudit.run(tmp.getRoot().getAbsolutePath());
        int passed = 0;
        for (ForestRequestAudit.Check check : checks) {
            if (check.pass) {
                passed++;
            }
        }
        assertEquals(0, passed);
        assertEquals(12, checks.size());
    }

    @Test
    public void patchedTreePassesAllChecks() throws Exception {
        copyFromRepo(AM + "MemberActionBudget.java");
        for (String name : FOREST_FILES) {
            copyFromRepo(F + name);
        }
        copyFromRepo(T + "MemberActionBudgetTest.java");
        write(TF + "ForestRequestAuditTest.java", "class ForestRequestAuditTest {}\n");
        write(TF + "ForestRequestGateTest.java", "class ForestRequestGateTest {}\n");

        List<ForestRequestAudit.Check> checks = ForestRequestAudit.run(tmp.getRoot().getAbsolutePath());
        int passed = 0;
        StringBuilder failed = new StringBuilder();
        for (ForestRequestAudit.Check check : checks) {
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
