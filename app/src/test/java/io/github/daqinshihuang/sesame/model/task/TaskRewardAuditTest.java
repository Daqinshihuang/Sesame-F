package io.github.daqinshihuang.sesame.model.task;

import static org.junit.Assert.assertEquals;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class TaskRewardAuditTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static final String J = "app/src/main/java/io/github/daqinshihuang/sesame/";

    private void write(String relative, String content) throws Exception {
        File file = new File(tmp.getRoot(), relative);
        file.getParentFile().mkdirs();
        Files.write(file.toPath(), content.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    public void emptyBaselineFailsAllChecks() {
        List<TaskRewardAudit.Check> checks = TaskRewardAudit.run(tmp.getRoot().getAbsolutePath());
        int passed = 0;
        for (TaskRewardAudit.Check check : checks) {
            if (check.pass) passed++;
        }
        assertEquals(0, passed);
        assertEquals(12, checks.size());
    }

    @Test
    public void patchedTreePassesAllChecks() throws Exception {
        write(J + "model/task/TaskRewardPolicy.java",
                "public final class TaskRewardPolicy {\n"
                        + "    public static boolean isClaimable(String raw) { return true; }\n"
                        + "    public static String[] promoActions(String raw) { return new String[0]; }\n"
                        + "    public static boolean isTerminal(String raw) { return false; }\n"
                        + "    public static String claimFlag(String module, String taskId) { return \"\"; }\n"
                        + "    public static String dailyFlag(String module, String action) { return \"\"; }\n"
                        + "}\n");

        write(J + "model/common/rpcCall/BasePromoTaskRpcCall.java",
                "public class BasePromoTaskRpcCall {\n"
                        + "    void doTask(String appletId, String tag, String name) {\n"
                        + "        String[] actions = TaskRewardPolicy.promoActions(status);\n"
                        + "        String latest = queryTaskStatus(appletId, taskId);\n"
                        + "        triggerStage(appletId, taskId, action, tag);\n"
                        + "    }\n"
                        + "    private static int triggerStage(String a, String b, String c, String d) { return 0; }\n"
                        + "}\n");

        write(J + "model/common/rpcCall/BaseTaskRpcCall.java",
                "public class BaseTaskRpcCall extends BasePromoTaskRpcCall {\n}\n");

        write(J + "model/task/antForest/AntForestTask.java",
                "final class AntForestTask {\n"
                        + "    void queryCommonSign() {\n"
                        + "        String flag = TaskRewardPolicy.dailyFlag(\"forest\", \"CommonSign\");\n"
                        + "        verifyCommonSign(currentSignKey);\n"
                        + "        Status.flagToday(flag);\n"
                        + "        JSONObject jo = TaskRewardPolicy.parseObject(AntForestRpcCall.queryTaskList());\n"
                        + "        TaskRewardPolicy.isSigned(record.opt(\"signed\"));\n"
                        + "        Log.i(TAG, \"森林任务项异常\");\n"
                        + "        doubleCheck = doForsetTaskList(taskInfoList, a, b);\n"
                        + "        doubleCheck = doForsetTaskList(taskInfoList, a, b);\n"
                        + "        Log.i(TAG, \"awardFinishedChildren item err\");\n"
                        + "        Log.i(TAG, \"doChildTask item err\");\n"
                        + "    }\n"
                        + "}\n");

        write(J + "model/task/antOrchard/AntOrchard.java",
                "class AntOrchard {\n"
                        + "    void orchardListTask() {\n"
                        + "        triggerTbTask(taskArray);\n"
                        + "        JSONObject t = taskArray.optJSONObject(i);\n"
                        + "        String flagKey = TaskRewardPolicy.claimFlag(\"orchard\", taskId);\n"
                        + "        TaskAward.confirmReceivedOrBlackList(\"农场广告施肥🎁\", k -> p(taskId), taskId, title, null, msg -> L(msg));\n"
                        + "        if (!MessageUtil.checkResultCode(TAG, rjo)) {}\n"
                        + "        Log.i(TAG, \"任务肥料项异常\");\n"
                        + "    }\n"
                        + "    private void triggerTbTask(JSONArray taskList) {}\n"
                        + "}\n");

        write(J + "model/task/antFarm/AntFarm.java",
                "class AntFarm {\n"
                        + "    void listFarmTask() {\n"
                        + "        try { TaskStatus.valueOf(rawStatus); } catch (IllegalArgumentException unknownStatus) {}\n"
                        + "        JSONArray ja = jo.optJSONArray(\"familyAwardRecordList\");\n"
                        + "        Log.i(TAG, \"familyAwardList item err\");\n"
                        + "    }\n"
                        + "}\n");

        write(J + "model/task/antOcean/AntOcean.java",
                "class AntOcean {\n"
                        + "    void queryTaskList() {\n"
                        + "        if (TaskRewardPolicy.isTerminal(taskStatus)) {}\n"
                        + "        String flagKey = TaskRewardPolicy.claimFlag(\"oceanReplica\", taskType);\n"
                        + "        probeReplicaTaskStatus(taskType);\n"
                        + "        claimable = probe == TaskAttemptPolicy.ProbeResult.FINISHED;\n"
                        + "    }\n"
                        + "}\n");

        write(J + "model/task/antDodo/AntDodo.java",
                "class AntDodo {\n"
                        + "    void taskList() {\n"
                        + "        if (TaskRewardPolicy.isClaimable(taskStatus)) {}\n"
                        + "        String flagKey = TaskRewardPolicy.claimFlag(\"dodo\", taskType);\n"
                        + "        Log.i(TAG, \"taskList item err\");\n"
                        + "    }\n"
                        + "}\n");

        List<TaskRewardAudit.Check> checks = TaskRewardAudit.run(tmp.getRoot().getAbsolutePath());
        int passed = 0;
        for (TaskRewardAudit.Check c : checks) {
            if (c.pass) passed++;
        }
        assertEquals(12, checks.size());
        assertEquals(12, passed);
    }
}
