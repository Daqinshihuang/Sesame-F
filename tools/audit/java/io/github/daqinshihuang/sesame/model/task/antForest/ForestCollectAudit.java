package io.github.daqinshihuang.sesame.model.task.antForest;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * 森林收能量加强接入复核（CI 可跑）。在仓库根运行：
 * {@code java io.github.daqinshihuang.sesame.model.task.antForest.ForestCollectAudit <repoRoot>}
 *
 * <p>检查 13 项是否已在收能量入口、气泡解析、补收上限与礼盒/保护/医疗回包接入。
 * 未改基线应 0/13；按本轮接入后 13/13。
 */
public final class ForestCollectAudit {

    private ForestCollectAudit() {
    }

    public static final class Check {
        public final String name;
        public final boolean pass;
        public final String detail;

        Check(String name, boolean pass, String detail) {
            this.name = name;
            this.pass = pass;
            this.detail = detail;
        }
    }

    private static final String J = "app/src/main/java/io/github/daqinshihuang/sesame/";
    private static final String POLICY = J + "model/task/antForest/ForestCollectPolicy.java";
    private static final String ENERGY = J + "model/task/antForest/AntForestEnergy.java";

    public static List<Check> run(String repoRoot) {
        List<Check> out = new ArrayList<>();
        String policy = read(repoRoot, POLICY);
        String energy = read(repoRoot, ENERGY);

        out.add(new Check("收能量入口门禁统一走 ForestCollectPolicy.shouldSkipCollect",
                policy.contains("public static boolean shouldSkipCollect(boolean hasErrorWait")
                        && count(energy, "ForestCollectPolicy.shouldSkipCollect(") >= 2,
                "收自己/收好友/直接 collectEnergy 各自判断 hasErrorWait 与限制，处罚态未被直接收取入口拦住"));

        out.add(new Check("服务端时间戳统一校验",
                policy.contains("public static boolean isUsableServerTime(long serverTime)")
                        && energy.contains("ForestCollectPolicy.isUsableServerTime(serverTime)"),
                "主页 now 字段无有效值时继续计算能量罩/成熟时间，会得到负剩余时间与错误蹲点"));

        out.add(new Check("气泡状态白名单校验，未知状态跳过而非抛异常",
                policy.contains("public static boolean isKnownCollectStatus(String raw)")
                        && count(energy, "ForestCollectPolicy.isKnownCollectStatus(") >= 2
                        && !energy.contains("CollectStatus.valueOf(canbubble.getString"),
                "CollectStatus.valueOf 对未知状态抛异常，整个好友的收取直接中断"));

        out.add(new Check("成功回包缺少 bubbles 时安全退出",
                energy.contains("收取回包缺少气泡列表")
                        && !energy.contains("JSONArray jaBubbles = jo.getJSONArray(\"bubbles\")"),
                "收取成功但无 bubbles 字段会抛异常，已收取结果被吞掉"));

        out.add(new Check("连续补收（canBeRobbedAgain）有轮次上限",
                policy.contains("public static final int MAX_ROB_ROUNDS = 4")
                        && count(energy, "ForestCollectPolicy.canRobAgain(") >= 2
                        && energy.contains("连续补收已达上限"),
                "服务端持续回 canBeRobbedAgain 时无限递归重发请求"));

        out.add(new Check("批量气泡上限统一钳位",
                policy.contains("public static int clampBatchSize(int requested)")
                        && energy.contains("ForestCollectPolicy.clampBatchSize("),
                "批量大小直接取降档值，缺少 [1,6] 边界保护"));

        out.add(new Check("礼盒收取逐项容错且字段可选",
                energy.contains("giftBox == null ? \"\" : giftBox.optString")
                        && energy.contains("单个礼盒解析/回包异常"),
                "礼盒 getId/title 严格解析，一条坏数据 break 掉后续礼盒"));

        out.add(new Check("保护能量逐项容错且 extInfo 判空",
                energy.contains("extInfo != null && extInfo.optInt")
                        && energy.contains("单条保护能量数据异常"),
                "extInfo 缺失会 NPE 并中断保护能量列表"));

        out.add(new Check("医疗健康/电子小票回包安全解析",
                count(energy, "JSONObject response = data == null ? null : data.optJSONObject") >= 1
                        && energy.contains("int remainBubble = Math.max(0, response.optInt"),
                "queryForestEnergy 对 data/response 严格解析，缺字段直接抛异常"));

        out.add(new Check("批量收取回包字段全部可选读取",
                energy.contains("bubble.optBoolean(\"canBeRobbedAgain\", false)")
                        && energy.contains("bubble.optInt(\"collectedEnergy\", 0)"),
                "批量回包的 id/canBeRobbedAgain/collectedEnergy 严格读取，畸形会中断记账"));

        out.add(new Check("单气泡收取回包字段可选读取",
                energy.contains("JSONObject bubble = jaBubbles.optJSONObject(0);")
                        && energy.contains("bubble.optInt(\"collectedEnergy\", 0)"),
                "单气泡回包使用 getJSONObject(0)/getInt，缺字段直接中断"));

        out.add(new Check("收取回包炸弹卡字段可选读取",
                count(energy, "JSONObject bombCardEffect = jo.optJSONObject(\"bombCardEffect\")") >= 2,
                "bombCardEffect 使用 getJSONObject，缺失时抛异常丢失本次收取结果"));

        out.add(new Check("主页数据可用性与受限判定分离",
                energy.contains("private boolean detectForestRestriction(String response)")
                        && energy.contains("if (detectForestRestriction(response)) {\n                return null;\n            }")
                        && energy.contains("detectForestRestriction(response);\n        return AntForestV2.hasErrorWait"),
                "querySelfHome 若沿用全局受限标记，已受限后拿到的有效主页会被丢弃（打地鼠/受赠道具/倍卡跟着失效）"));

        return out;
    }

    private static int count(String text, String needle) {
        int count = 0;
        int from = 0;
        while (true) {
            int idx = text.indexOf(needle, from);
            if (idx < 0) {
                return count;
            }
            count++;
            from = idx + needle.length();
        }
    }

    private static String read(String root, String relative) {
        try {
            byte[] bytes = Files.readAllBytes(new File(root, relative).toPath());
            return new String(bytes, StandardCharsets.UTF_8);
        } catch (Throwable ignored) {
            return "";
        }
    }

    public static void main(String[] args) {
        if (args.length < 1) {
            System.out.println("用法：ForestCollectAudit <repoRoot>");
            return;
        }
        List<Check> checks = run(args[0]);
        int passed = 0;
        for (Check check : checks) {
            System.out.println((check.pass ? "[PASS] " : "[FAIL] ") + check.name);
            if (!check.pass) {
                System.out.println("       " + check.detail);
            }
            if (check.pass) {
                passed++;
            }
        }
        System.out.println("结果：" + passed + "/" + checks.size() + " 通过");
        if (passed != checks.size()) {
            System.exit(1);
        }
    }
}
