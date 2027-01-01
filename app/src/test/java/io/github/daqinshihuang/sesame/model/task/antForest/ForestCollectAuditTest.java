package io.github.daqinshihuang.sesame.model.task.antForest;

import static org.junit.Assert.assertEquals;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class ForestCollectAuditTest {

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
        List<ForestCollectAudit.Check> checks = ForestCollectAudit.run(tmp.getRoot().getAbsolutePath());
        int passed = 0;
        for (ForestCollectAudit.Check check : checks) {
            if (check.pass) passed++;
        }
        assertEquals(0, passed);
        assertEquals(13, checks.size());
    }

    @Test
    public void patchedTreePassesAllChecks() throws Exception {
        write(J + "model/task/antForest/ForestCollectPolicy.java",
                "public final class ForestCollectPolicy {\n"
                        + "    public static final int MAX_ROB_ROUNDS = 4;\n"
                        + "    public static boolean shouldSkipCollect(boolean hasErrorWait, boolean restricted, boolean punishedToday) { return false; }\n"
                        + "    public static boolean isUsableServerTime(long serverTime) { return serverTime > 0; }\n"
                        + "    public static boolean isKnownCollectStatus(String raw) { return true; }\n"
                        + "    public static int clampBatchSize(int requested) { return 1; }\n"
                        + "    public static boolean canRobAgain(Integer c) { return true; }\n"
                        + "}\n");

        write(J + "model/task/antForest/AntForestEnergy.java",
                "final class AntForestEnergy {\n"
                        + "    void collectUserEnergy() {\n"
                        + "        if (ForestCollectPolicy.shouldSkipCollect(a, b, c)) {}\n"
                        + "        if (ForestCollectPolicy.shouldSkipCollect(a, b, c)) {}\n"
                        + "        if (!ForestCollectPolicy.isUsableServerTime(serverTime)) {}\n"
                        + "        if (!ForestCollectPolicy.isKnownCollectStatus(a)) {}\n"
                        + "        if (!ForestCollectPolicy.isKnownCollectStatus(b)) {}\n"
                        + "        if (ForestCollectPolicy.canRobAgain(a)) {}\n"
                        + "        if (ForestCollectPolicy.canRobAgain(b)) {}\n"
                        + "        int batchLimit = ForestCollectPolicy.clampBatchSize(x);\n"
                        + "        Log.forest(\"收取回包缺少气泡列表\");\n"
                        + "        Log.forest(\"连续补收已达上限\");\n"
                        + "        String id = giftBox == null ? \"\" : giftBox.optString(\"giftBoxId\", \"\");\n"
                        + "        Log.i(TAG, \"单个礼盒解析/回包异常\");\n"
                        + "        if (extInfo != null && extInfo.optInt(\"restTimes\", 0) == 0) {}\n"
                        + "        Log.i(TAG, \"单条保护能量数据异常\");\n"
                        + "        JSONObject response = data == null ? null : data.optJSONObject(\"response\");\n"
                        + "        int remainBubble = Math.max(0, response.optInt(\"remainBubble\", 0));\n"
                        + "        if (bubble.optBoolean(\"canBeRobbedAgain\", false)) {}\n"
                        + "        int e = bubble.optInt(\"collectedEnergy\", 0);\n"
                        + "        JSONObject bubble = jaBubbles.optJSONObject(0);\n"
                        + "        JSONObject bombCardEffect = jo.optJSONObject(\"bombCardEffect\");\n"
                        + "        JSONObject bombCardEffect = jo.optJSONObject(\"bombCardEffect\");\n"
                        + "    }\n"
                        + "    private boolean detectForestRestriction(String response) { return false; }\n"
                        + "    JSONObject querySelfHome() {\n"
                        + "            if (detectForestRestriction(response)) {\n"
                        + "                return null;\n"
                        + "            }\n"
                        + "    }\n"
                        + "    boolean blockForestCollectIfBanned(String response) {\n"
                        + "        detectForestRestriction(response);\n"
                        + "        return AntForestV2.hasErrorWait || x;\n"
                        + "    }\n"
                        + "}\n");

        List<ForestCollectAudit.Check> checks = ForestCollectAudit.run(tmp.getRoot().getAbsolutePath());
        int passed = 0;
        for (ForestCollectAudit.Check c : checks) {
            if (c.pass) passed++;
        }
        assertEquals(13, checks.size());
        assertEquals(13, passed);
    }
}
